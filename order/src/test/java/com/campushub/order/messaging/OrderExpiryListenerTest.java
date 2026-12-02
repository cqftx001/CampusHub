package com.campushub.order.messaging;

import com.campushub.order.service.OrderService;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderExpiryListenerTest {

    private final OrderService orderService = mock(OrderService.class);
    private final Channel channel = mock(Channel.class);
    private final OrderExpiryListener listener = new OrderExpiryListener(orderService);

    @Test
    void acksAfterExpiringTheOrder() throws Exception {
        UUID orderId = UUID.randomUUID();
        when(orderService.expireIfDue(eq(orderId), any())).thenReturn(true);

        listener.onExpired(orderId.toString(), channel, 7L);

        verify(orderService).expireIfDue(eq(orderId), any());
        verify(channel).basicAck(7L, false);
    }

    @Test
    void acksEvenWhenNothingToDo() throws Exception {
        // 订单已被买家取消/卖家完成，或者是重复消息：expireIfDue 返回 false，正常 ack 掉
        UUID orderId = UUID.randomUUID();
        when(orderService.expireIfDue(eq(orderId), any())).thenReturn(false);

        listener.onExpired(orderId.toString(), channel, 8L);

        verify(channel).basicAck(8L, false);
    }

    @Test
    void nacksWithoutRequeueOnFailure() throws Exception {
        UUID orderId = UUID.randomUUID();
        when(orderService.expireIfDue(eq(orderId), any())).thenThrow(new IllegalStateException("db down"));

        listener.onExpired(orderId.toString(), channel, 9L);

        // requeue=false：不无限重试，交给兜底扫表
        verify(channel).basicNack(9L, false, false);
    }

    @Test
    void malformedMessageIsDropped() throws Exception {
        listener.onExpired("not-a-uuid", channel, 10L);

        verify(channel).basicNack(10L, false, false);
    }
}
