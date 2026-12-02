package com.campushub.order.job;

import com.campushub.order.repository.OrderRepository;
import com.campushub.order.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 兜底扫表：每 5 分钟找一批"已过期但还在 RESERVED"的订单，逐个取消并释放商品。
 *
 * <p>主路径是 RabbitMQ 延迟消息（见 messaging 包）。但消息可能丢：下单事务提交了，
 * 发消息时 RabbitMQ 刚好挂了；或者消费者处理失败把消息丢弃了。这个任务把这些漏网的订单捞回来。
 * 有了它，MQ 就算完全不可用，订单最多也只是晚几分钟取消。</p>
 *
 * <p>每个订单单独一个事务（调用 OrderService.expireIfDue），一个失败不影响其他订单。</p>
 */
@Component
public class OrderExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(OrderExpiryJob.class);

    /** 每次最多处理多少个，避免积压很多时一次跑太久。剩下的下一轮再处理。 */
    static final int BATCH_SIZE = 50;

    private final OrderRepository orderRepository;
    private final OrderService orderService;

    public OrderExpiryJob(OrderRepository orderRepository, OrderService orderService) {
        this.orderRepository = orderRepository;
        this.orderService = orderService;
    }

    @Scheduled(fixedDelayString = "${campushub.order.expiry-scan-interval:5m}")
    public void run() {
        cancelExpiredReservations(Instant.now());
    }

    /** Returns how many orders were actually cancelled. Public so tests can call it directly. */
    public int cancelExpiredReservations(Instant now) {
        List<UUID> orderIds = orderRepository.findExpiredReservationIds(now, PageRequest.of(0, BATCH_SIZE));

        int cancelled = 0;
        for (UUID orderId : orderIds) {
            try {
                if (orderService.expireIfDue(orderId, now)) {
                    cancelled++;
                }
            } catch (RuntimeException exception) {
                // 例如行锁等待超时：记日志，下一轮会再扫到它
                log.warn("Failed to expire order {}", orderId, exception);
            }
        }

        if (cancelled > 0) {
            log.info("Cancelled {} expired reservation(s)", cancelled);
        }
        return cancelled;
    }
}
