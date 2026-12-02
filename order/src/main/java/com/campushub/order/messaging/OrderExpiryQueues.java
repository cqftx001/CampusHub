package com.campushub.order.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 用"队列 TTL + 死信"实现延迟消息（不需要装 delayed-message 插件）：
 * <pre>
 *   下单成功 ──► order.reservation.delay.{ttl} 队列（没有消费者，消息在里面"等" TTL）
 *                      │ TTL 到期，消息变成死信
 *                      ▼
 *               order.reservation.dlx 交换机 ──► order.reservation.expired 队列 ──► OrderExpiryListener
 * </pre>
 *
 * <p>为什么 TTL 设在队列上而不是每条消息上：RabbitMQ 只检查队头消息是否过期。
 * 如果每条消息 TTL 不同，一条 TTL 很长的消息排在前面，后面短 TTL 的消息会被它堵住。
 * 队列级 TTL 让所有消息过期时间相同，先进的一定先过期，没有这个问题。</p>
 *
 * <p>队列名带上 TTL（例如 order.reservation.delay.900000ms）：RabbitMQ 不允许用不同参数重新声明
 * 同名队列，所以改 TTL 时直接用一个新队列，旧队列里的消息照常到期、照常进死信。</p>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "campushub.order.expiry-mq-enabled", havingValue = "true", matchIfMissing = true)
public class OrderExpiryQueues {

    public static final String DEAD_LETTER_EXCHANGE = "order.reservation.dlx";
    public static final String EXPIRED_QUEUE = "order.reservation.expired";
    public static final String EXPIRED_ROUTING_KEY = "order.reservation.expired";

    @Bean
    public Queue reservationDelayQueue(@Value("${campushub.order.reservation-ttl:2h}") Duration reservationTtl) {
        return QueueBuilder.durable(delayQueueName(reservationTtl))
                .ttl((int) reservationTtl.toMillis())
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(EXPIRED_ROUTING_KEY)
                .build();
    }

    public static String delayQueueName(Duration reservationTtl) {
        return "order.reservation.delay." + reservationTtl.toMillis() + "ms";
    }

    @Bean
    public DirectExchange reservationDeadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE);
    }

    @Bean
    public Queue reservationExpiredQueue() {
        return QueueBuilder.durable(EXPIRED_QUEUE).build();
    }

    @Bean
    public Binding reservationExpiredBinding() {
        return BindingBuilder.bind(reservationExpiredQueue())
                .to(reservationDeadLetterExchange())
                .with(EXPIRED_ROUTING_KEY);
    }
}
