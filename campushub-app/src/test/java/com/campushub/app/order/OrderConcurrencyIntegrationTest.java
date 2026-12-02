package com.campushub.app.order;

import com.campushub.app.support.MarketplaceFixtures;
import com.campushub.marketplace.domain.Listing;
import com.campushub.marketplace.domain.ListingStatus;
import com.campushub.marketplace.error.MarketplaceErrorCode;
import com.campushub.marketplace.repository.CategoryRepository;
import com.campushub.marketplace.repository.ListingRepository;
import com.campushub.order.domain.OrderStatus;
import com.campushub.order.domain.PurchaseOrder;
import com.campushub.order.dto.CreateOrderRequest;
import com.campushub.order.repository.OrderRepository;
import com.campushub.order.service.OrderService;
import com.campushub.order.vo.OrderView;
import com.campushub.shared.error.BaseException;
import com.campushub.shared.error.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real threads, real transactions, real row locks (H2 in PostgreSQL mode).
 * No test-managed transaction: every call commits exactly as in production.
 */
@SpringBootTest
@ActiveProfiles("test")
class OrderConcurrencyIntegrationTest {

    private static final int BUYERS = 20;

    @Autowired private OrderService orderService;
    @Autowired private OrderRepository orderRepository;
    @Autowired private ListingRepository listingRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MarketplaceFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new MarketplaceFixtures(listingRepository, categoryRepository, jdbcTemplate);
    }

    @AfterEach
    void tearDown() {
        fixtures.cleanUp();
    }

    @RepeatedTest(3)
    void twentyBuyersReserveTheSameListing_exactlyOneSucceeds() throws Exception {
        UUID sellerId = UUID.randomUUID();
        Listing listing = fixtures.activeListing(sellerId, "120.00");

        List<Callable<OrderView>> attempts = new ArrayList<>();
        for (int i = 0; i < BUYERS; i++) {
            UUID buyerId = UUID.randomUUID();
            attempts.add(() -> orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null)));
        }

        RaceResult<OrderView> result = race(attempts);

        assertThat(result.successes()).hasSize(1);
        assertThat(result.failures()).hasSize(BUYERS - 1);
        // 失败方必须是“干净”的业务失败（409），而不是 500 / 死锁 / 超时
        assertThat(result.failures())
                .allSatisfy(failure -> assertThat(errorCodeOf(failure))
                        .isIn(MarketplaceErrorCode.LISTING_NOT_RESERVABLE));

        assertThat(listingRepository.findById(listing.getId()).orElseThrow().getStatus())
                .isEqualTo(ListingStatus.RESERVED);
        assertThat(orderRepository.countByListingIdAndStatus(listing.getId(), OrderStatus.RESERVED))
                .isEqualTo(1);
        assertThat(orderRepository.findByActiveListingId(listing.getId()).orElseThrow().getBuyerAccountId())
                .isEqualTo(result.successes().getFirst().buyerAccountId());
    }

    @RepeatedTest(3)
    void buyerCancelRacesSellerComplete_exactlyOneWinsAndStateStaysConsistent() throws Exception {
        UUID sellerId = UUID.randomUUID();
        UUID buyerId = UUID.randomUUID();
        Listing listing = fixtures.activeListing(sellerId, "80.00");
        UUID orderId = orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null)).id();

        RaceResult<OrderView> result = race(List.of(
                () -> orderService.cancel(buyerId, orderId),
                () -> orderService.complete(sellerId, orderId)
        ));

        assertThat(result.successes()).hasSize(1);
        assertThat(result.failures()).hasSize(1);

        PurchaseOrder order = orderRepository.findById(orderId).orElseThrow();
        ListingStatus listingStatus = listingRepository.findById(listing.getId()).orElseThrow().getStatus();

        // 订单状态与商品状态必须成对出现
        if (order.getStatus() == OrderStatus.CANCELLED) {
            assertThat(listingStatus).isEqualTo(ListingStatus.ACTIVE);
        } else {
            assertThat(order.getStatus()).isEqualTo(OrderStatus.COMPLETED);
            assertThat(listingStatus).isEqualTo(ListingStatus.SOLD);
        }
    }

    @Test
    void sameBuyerRetryingIsIdempotent() {
        UUID buyerId = UUID.randomUUID();
        Listing listing = fixtures.activeListing(UUID.randomUUID(), "50.00");

        OrderView first = orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), "after class"));
        OrderView retry = orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), "after class"));

        assertThat(retry.id()).isEqualTo(first.id());
        assertThat(orderRepository.countByListingIdAndStatus(listing.getId(), OrderStatus.RESERVED)).isEqualTo(1);
    }

    @Test
    void cancelledListingCanBeReservedAgain() {
        UUID firstBuyer = UUID.randomUUID();
        UUID secondBuyer = UUID.randomUUID();
        Listing listing = fixtures.activeListing(UUID.randomUUID(), "50.00");

        OrderView first = orderService.reserve(firstBuyer, new CreateOrderRequest(listing.getId(), null));
        orderService.cancel(firstBuyer, first.id());
        OrderView second = orderService.reserve(secondBuyer, new CreateOrderRequest(listing.getId(), null));

        assertThat(second.status()).isEqualTo(OrderStatus.RESERVED);
        assertThat(orderRepository.findById(first.id()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(listingRepository.findById(listing.getId()).orElseThrow().getStatus())
                .isEqualTo(ListingStatus.RESERVED);
    }

    @Test
    void databaseConstraintRejectsSecondActiveReservationEvenWithoutTheLock() {
        Listing listing = fixtures.activeListing(UUID.randomUUID(), "50.00");

        orderRepository.saveAndFlush(order(listing, UUID.randomUUID()));

        // 绕过 service 和行锁直接写库，唯一约束仍然拦住第二个 RESERVED 订单
        assertThatThrownBy(() -> orderRepository.saveAndFlush(order(listing, UUID.randomUUID())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // --- helper ---

    private static PurchaseOrder order(Listing listing, UUID buyerId) {
        return new PurchaseOrder(
                listing.getId(),
                buyerId,
                listing.getSellerAccountId(),
                listing.getTitle(),
                listing.getPrice(),
                listing.getCurrency(),
                null,
                java.time.Instant.now().plus(java.time.Duration.ofHours(48))
        );
    }

    private static ErrorCode errorCodeOf(Throwable failure) {
        assertThat(failure).isInstanceOf(BaseException.class);
        return ((BaseException) failure).getErrorCode();
    }

    private record RaceResult<T>(List<T> successes, List<Throwable> failures) {
    }

    /** Releases all callers at the same instant with a start gate. */
    private static <T> RaceResult<T> race(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<T> successes = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        successes.add(task.call());
                    } catch (Throwable failure) {
                        failures.add(failure);
                    }
                    return null;
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        return new RaceResult<>(List.copyOf(successes), List.copyOf(failures));
    }
}
