package com.campushub.app.order;

import com.campushub.app.support.MarketplaceFixtures;
import com.campushub.marketplace.domain.Listing;
import com.campushub.marketplace.domain.ListingStatus;
import com.campushub.marketplace.error.MarketplaceErrorCode;
import com.campushub.marketplace.repository.CategoryRepository;
import com.campushub.marketplace.repository.ListingRepository;
import com.campushub.order.domain.CancelReason;
import com.campushub.order.domain.OrderStatus;
import com.campushub.order.dto.CreateOrderRequest;
import com.campushub.order.dto.OrderRole;
import com.campushub.order.error.OrderErrorCode;
import com.campushub.order.service.OrderService;
import com.campushub.order.vo.OrderView;
import com.campushub.shared.error.BaseException;
import com.campushub.shared.error.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class OrderServiceIntegrationTest {

    @Autowired private OrderService orderService;
    @Autowired private ListingRepository listingRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MarketplaceFixtures fixtures;
    private UUID sellerId;
    private UUID buyerId;
    private Listing listing;

    @BeforeEach
    void setUp() {
        fixtures = new MarketplaceFixtures(listingRepository, categoryRepository, jdbcTemplate);
        sellerId = UUID.randomUUID();
        buyerId = UUID.randomUUID();
        listing = fixtures.activeListing(sellerId, "199.99");
    }

    @AfterEach
    void tearDown() {
        fixtures.cleanUp();
    }

    @Test
    void reserveSnapshotsPriceAndReservesListing() {
        OrderView order = orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), " after 5pm "));

        assertThat(order.status()).isEqualTo(OrderStatus.RESERVED);
        assertThat(order.sellerAccountId()).isEqualTo(sellerId);
        assertThat(order.price()).isEqualByComparingTo("199.99");
        assertThat(order.pickupNote()).isEqualTo("after 5pm");
        assertThat(listingStatus()).isEqualTo(ListingStatus.RESERVED);

        // 卖家之后改价，历史订单金额不变
        jdbcTemplate.update("UPDATE marketplace.listings SET price = 10.00 WHERE id = ?", listing.getId());
        assertThat(orderService.getOrder(buyerId, order.id()).price()).isEqualByComparingTo(new BigDecimal("199.99"));
    }

    @Test
    void sellerCannotBuyOwnListing() {
        assertThatThrownBy(() -> orderService.reserve(sellerId, new CreateOrderRequest(listing.getId(), null)))
                .extracting(OrderServiceIntegrationTest::code)
                .isEqualTo(MarketplaceErrorCode.SELF_RESERVATION);
        assertThat(listingStatus()).isEqualTo(ListingStatus.ACTIVE);
    }

    @Test
    void withdrawnListingCannotBeReserved() {
        Listing loaded = listingRepository.findById(listing.getId()).orElseThrow();
        loaded.changeStatus(ListingStatus.WITHDRAWN);
        listingRepository.saveAndFlush(loaded);

        assertThatThrownBy(() -> orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null)))
                .extracting(OrderServiceIntegrationTest::code)
                .isEqualTo(MarketplaceErrorCode.LISTING_NOT_RESERVABLE);
    }

    @Test
    void outsiderCannotSeeOrTouchTheOrder() {
        UUID orderId = orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null)).id();
        UUID outsider = UUID.randomUUID();

        assertThatThrownBy(() -> orderService.getOrder(outsider, orderId))
                .extracting(OrderServiceIntegrationTest::code).isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
        assertThatThrownBy(() -> orderService.cancel(outsider, orderId))
                .extracting(OrderServiceIntegrationTest::code).isEqualTo(OrderErrorCode.ORDER_NOT_FOUND);
        assertThat(listingStatus()).isEqualTo(ListingStatus.RESERVED);
    }

    @Test
    void onlySellerCompletesAndListingBecomesSold() {
        UUID orderId = orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null)).id();

        assertThatThrownBy(() -> orderService.complete(buyerId, orderId))
                .extracting(OrderServiceIntegrationTest::code).isEqualTo(OrderErrorCode.ONLY_SELLER_CAN_COMPLETE);

        OrderView completed = orderService.complete(sellerId, orderId);
        assertThat(completed.status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(listingStatus()).isEqualTo(ListingStatus.SOLD);

        // 终态不可再变
        assertThatThrownBy(() -> orderService.cancel(buyerId, orderId))
                .extracting(OrderServiceIntegrationTest::code).isEqualTo(OrderErrorCode.INVALID_ORDER_TRANSITION);
        assertThat(listingStatus()).isEqualTo(ListingStatus.SOLD);
    }

    @Test
    void sellerCancelReleasesListingAndRecordsWhoCancelled() {
        UUID orderId = orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null)).id();

        OrderView cancelled = orderService.cancel(sellerId, orderId);

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.cancelledByAccountId()).isEqualTo(sellerId);
        assertThat(cancelled.cancelReason()).isEqualTo(CancelReason.SELLER);
        assertThat(listingStatus()).isEqualTo(ListingStatus.ACTIVE);
    }

    @Test
    void failedOrderInsertRollsBackTheListingReservation() {
        // 人为制造脏数据：另一个买家已有 RESERVED 订单，但商品仍是 ACTIVE
        Instant now = Instant.now();
        jdbcTemplate.update("""
                INSERT INTO ordering.orders (id, listing_id, active_listing_id, buyer_account_id, seller_account_id,
                    listing_title, price, currency, status, created_at, updated_at, expires_at, version)
                VALUES (?, ?, ?, ?, ?, 't', 1.00, 'USD', 'RESERVED', ?, ?, ?, 0)
                """, UUID.randomUUID(), listing.getId(), listing.getId(), UUID.randomUUID(), sellerId,
                java.sql.Timestamp.from(now), java.sql.Timestamp.from(now),
                java.sql.Timestamp.from(now.plusSeconds(3600)));

        assertThatThrownBy(() -> orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null)))
                .extracting(OrderServiceIntegrationTest::code).isEqualTo(OrderErrorCode.LISTING_ALREADY_RESERVED);

        // listing 的 ACTIVE→RESERVED 已在同一事务里执行过，必须随订单插入失败一起回滚
        assertThat(listingStatus()).isEqualTo(ListingStatus.ACTIVE);
    }

    @Test
    void buyerAndSellerSeeTheOrderInTheirOwnLists() {
        orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null));

        assertThat(orderService.listOrders(buyerId, OrderRole.BUYER, 0, 10).items()).hasSize(1);
        assertThat(orderService.listOrders(sellerId, OrderRole.SELLER, 0, 10).items()).hasSize(1);
        assertThat(orderService.listOrders(buyerId, OrderRole.SELLER, 0, 10).items()).isEmpty();
    }

    private ListingStatus listingStatus() {
        return listingRepository.findById(listing.getId()).orElseThrow().getStatus();
    }

    private static ErrorCode code(Throwable throwable) {
        return ((BaseException) throwable).getErrorCode();
    }
}
