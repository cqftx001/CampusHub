package com.campushub.order.messaging;

import com.campushub.order.event.OrderReservedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Duration;

/**
 * 下单事务提交成功后，把订单 id 发到延迟队列。
 *
 * <p>发送失败只记日志、不抛异常：订单已经提交了，不能因为 MQ 挂了让用户看到下单失败。
 * 漏掉的这一条由 OrderExpiryJob 兜底扫表处理。</p>
 */
@Component
@ConditionalOnProperty(name = "campushub.order.expiry-mq-enabled", havingValue = "true", matchIfMissing = true)
public class OrderReservedEventListener {

    private static final Logger log = LoggerFactory.getLogger(OrderReservedEventListener.class);

    private final RabbitTemplate rabbitTemplate;
    private final String delayQueue;

    public OrderReservedEventListener(
            RabbitTemplate rabbitTemplate,
            @Value("${campushub.order.reservation-ttl:2h}") Duration reservationTtl
    ) {
        this.rabbitTemplate = rabbitTemplate;
        this.delayQueue = OrderExpiryQueues.delayQueueName(reservationTtl);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderReserved(OrderReservedEvent event) {
        try {
            // 默认交换机("")按队列名路由，直接投到延迟队列
            rabbitTemplate.convertAndSend("", delayQueue, event.orderId().toString());
        } catch (RuntimeException exception) {
            log.warn("Could not publish expiry message for order {}; the fallback scan will handle it",
                    event.orderId(), exception);
        }
    }
}
