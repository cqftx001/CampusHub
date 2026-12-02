package com.campushub.app.order;

import com.campushub.app.support.MarketplaceFixtures;
import com.campushub.marketplace.domain.Listing;
import com.campushub.marketplace.domain.ListingStatus;
import com.campushub.marketplace.repository.CategoryRepository;
import com.campushub.marketplace.repository.ListingRepository;
import com.campushub.order.domain.CancelReason;
import com.campushub.order.domain.OrderStatus;
import com.campushub.order.dto.CreateOrderRequest;
import com.campushub.order.service.OrderService;
import com.campushub.order.vo.OrderView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端：真实 RabbitMQ 上走一遍 下单 → 延迟队列 → 死信 → 消费者取消订单。
 * TTL 调成 2 秒。只有本地 5672 端口有 RabbitMQ（docker compose up rabbitmq）时才运行，否则跳过。
 */
@EnabledIf("rabbitAvailable")
@SpringBootTest(properties = {
        "campushub.order.expiry-mq-enabled=true",
        "campushub.order.reservation-ttl=2s",
        "spring.rabbitmq.host=localhost"
})
@ActiveProfiles("test")
class OrderExpiryRabbitMqTest {

    @Autowired private OrderService orderService;
    @Autowired private ListingRepository listingRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MarketplaceFixtures fixtures;

    static boolean rabbitAvailable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", 5672), 300);
            return true;
        } catch (IOException exception) {
            return false;
        }
    }

    @AfterEach
    void tearDown() {
        if (fixtures != null) {
            fixtures.cleanUp();
        }
    }

    @Test
    void reservationIsCancelledWhenTheDelayedMessageArrives() throws Exception {
        fixtures = new MarketplaceFixtures(listingRepository, categoryRepository, jdbcTemplate);
        UUID sellerId = UUID.randomUUID();
        UUID buyerId = UUID.randomUUID();
        Listing listing = fixtures.activeListing(sellerId, "30.00");

        OrderView order = orderService.reserve(buyerId, new CreateOrderRequest(listing.getId(), null));
        assertThat(order.status()).isEqualTo(OrderStatus.RESERVED);

        // TTL 2s，最多等 10s
        OrderView latest = order;
        for (int i = 0; i < 50 && latest.status() == OrderStatus.RESERVED; i++) {
            Thread.sleep(200);
            latest = orderService.getOrder(buyerId, order.id());
        }

        assertThat(latest.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(latest.cancelReason()).isEqualTo(CancelReason.TIMEOUT);
        assertThat(listingRepository.findById(listing.getId()).orElseThrow().getStatus())
                .isEqualTo(ListingStatus.ACTIVE);
    }
}
