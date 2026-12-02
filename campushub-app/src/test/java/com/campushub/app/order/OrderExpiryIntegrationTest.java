package com.campushub.app.order;

import com.campushub.app.support.MarketplaceFixtures;
import com.campushub.marketplace.domain.Listing;
import com.campushub.marketplace.domain.ListingStatus;
import com.campushub.marketplace.repository.CategoryRepository;
import com.campushub.marketplace.repository.ListingRepository;
import com.campushub.order.domain.CancelReason;
import com.campushub.order.domain.OrderStatus;
import com.campushub.order.dto.CreateOrderRequest;
import com.campushub.order.error.OrderErrorCode;
import com.campushub.order.event.OrderReservedEvent;
import com.campushub.order.job.OrderExpiryJob;
import com.campushub.order.service.OrderService;
import com.campushub.order.vo.OrderView;
import com.campushub.shared.error.BaseException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 预占超时：过期的 RESERVED 订单被取消，商品放回 ACTIVE。
 * 测试环境没有 RabbitMQ，定时器也关掉了；这里直接调用 expireIfDue（MQ 消费者调的就是它）
 * 和兜底扫表 job 的方法。
 */
@SpringBootTest
@ActiveProfiles("test")
@RecordApplicationEvents
class OrderExpiryIntegrationTest {

    @Autowired private OrderService orderService;
    @Autowired private OrderExpiryJob expiryJob;
    @Autowired private ListingRepository listingRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ApplicationEvents events;

    private MarketplaceFixtures fixtures;
    private UUID sellerId;
    private UUID buyerId;
    private Listing listing;

    @BeforeEach
    void setUp() {
        fixtures = new MarketplaceFixtures(listingRepository, categoryRepository, jdbcTemplate);
        sellerId = UUID.randomUUID();
        buyerId = UUID.randomUUID();
        listing = fixtures.activeListing(sellerId, "80.00");
    }

    @AfterEach
    void tearDown() {
        fixtures.cleanUp();
    }

    @Test
    void newOrderExpiresAfterConfiguredTtl() {
        Instant before = Instant.now();
        OrderView order = reserve();

        // application-test.yml: reservation-ttl = 2h
        assertThat(order.expiresAt()).isBetween(
                before.plus(Duration.ofHours(2)),
                Instant.now().plus(Duration.ofHours(2)));
        assertThat(order.cancelReason()).isNull();
    }

    @Test
    void reservingPublishesOneEventForTheDelayQueue() {
        OrderView order = reserve();
        // 同一买家重复提交走幂等分支，不应再发一条延迟消息
        reserve();

        assertThat(events.stream(OrderReservedEvent.class))
                .containsExactly(new OrderReservedEvent(order.id()));
    }

    @Test
    void expiredReservationIsCancelledAndListingGoesBackOnSale() {
        UUID orderId = reserve().id();
        moveExpiryToThePast(orderId);

        int cancelled = expiryJob.cancelExpiredReservations(Instant.now());

        assertThat(cancelled).isEqualTo(1);
        OrderView order = orderService.getOrder(buyerId, orderId);
        assertThat(order.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.cancelReason()).isEqualTo(CancelReason.TIMEOUT);
        assertThat(order.cancelledByAccountId()).isNull();
        assertThat(listingStatus()).isEqualTo(ListingStatus.ACTIVE);

        // 商品重新上架后，别人可以再下单
        OrderView next = orderService.reserve(UUID.randomUUID(), new CreateOrderRequest(listing.getId(), null));
        assertThat(next.status()).isEqualTo(OrderStatus.RESERVED);
    }

    @Test
    void reservationThatHasNotExpiredIsLeftAlone() {
        UUID orderId = reserve().id();

        int cancelled = expiryJob.cancelExpiredReservations(Instant.now());

        assertThat(cancelled).isZero();
        assertThat(orderService.getOrder(buyerId, orderId).status()).isEqualTo(OrderStatus.RESERVED);
        assertThat(listingStatus()).isEqualTo(ListingStatus.RESERVED);
    }

    @Test
    void sellerCompletesFirstThenExpiryDoesNothing() {
        UUID orderId = reserve().id();
        moveExpiryToThePast(orderId);

        // 已过期但还没被扫到时，卖家抢先确认交易 —— 交易有效
        orderService.complete(sellerId, orderId);

        assertThat(orderService.expireIfDue(orderId, Instant.now())).isFalse();
        assertThat(orderService.getOrder(buyerId, orderId).status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(listingStatus()).isEqualTo(ListingStatus.SOLD);
    }

    @Test
    void expiryFirstThenSellerCannotComplete() {
        UUID orderId = reserve().id();
        moveExpiryToThePast(orderId);

        assertThat(orderService.expireIfDue(orderId, Instant.now())).isTrue();

        assertThatThrownBy(() -> orderService.complete(sellerId, orderId))
                .extracting(t -> ((BaseException) t).getErrorCode())
                .isEqualTo(OrderErrorCode.INVALID_ORDER_TRANSITION);
        assertThat(listingStatus()).isEqualTo(ListingStatus.ACTIVE);
    }

    @Test
    void runningTheJobTwiceOnlyCancelsOnce() {
        // 模拟两台实例先后处理同一个订单：第二次拿到锁后发现已经取消，直接跳过
        UUID orderId = reserve().id();
        moveExpiryToThePast(orderId);
        Instant now = Instant.now();

        assertThat(orderService.expireIfDue(orderId, now)).isTrue();
        assertThat(orderService.expireIfDue(orderId, now)).isFalse();
        assertThat(expiryJob.cancelExpiredReservations(now)).isZero();
    }

    @Test
    void userCancelRecordsBuyerAsReason() {
        UUID orderId = reserve().id();

        OrderView cancelled = orderService.cancel(buyerId, orderId);

        assertThat(cancelled.cancelReason()).isEqualTo(CancelReason.BUYER);
        assertThat(cancelled.cancelledByAccountId()).isEqualTo(buyerId);
    }

    // --- helper ---

    private OrderView reserve() {
        return orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null));
    }

    private void moveExpiryToThePast(UUID orderId) {
        jdbcTemplate.update("UPDATE ordering.orders SET expires_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), orderId);
    }

    private ListingStatus listingStatus() {
        return listingRepository.findById(listing.getId()).orElseThrow().getStatus();
    }
}
