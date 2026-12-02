package com.campushub.order.messaging;

import com.campushub.order.service.OrderService;
import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/**
 * 消费"到期"消息：调用和扫表同一个 expireIfDue，所以重复消息、订单已完成/已取消都安全。
 *
 * <p>手动 ack：处理成功才 ack。处理失败就 nack 且不重新入队（requeue=false），
 * 避免一条坏消息无限重试；这个订单之后由兜底扫表再处理。</p>
 */
@Component
@ConditionalOnProperty(name = "campushub.order.expiry-mq-enabled", havingValue = "true", matchIfMissing = true)
public class OrderExpiryListener {

    private static final Logger log = LoggerFactory.getLogger(OrderExpiryListener.class);

    private final OrderService orderService;

    public OrderExpiryListener(OrderService orderService) {
        this.orderService = orderService;
    }

    @RabbitListener(queues = OrderExpiryQueues.EXPIRED_QUEUE, ackMode = "MANUAL")
    public void onExpired(String orderId, Channel channel,
                          @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            boolean cancelled = orderService.expireIfDue(UUID.fromString(orderId), Instant.now());
            if (cancelled) {
                log.info("Order {} reservation expired and was cancelled", orderId);
            }
            channel.basicAck(deliveryTag, false);
        } catch (RuntimeException exception) {
            log.warn("Failed to expire order {}; leaving it to the fallback scan", orderId, exception);
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
