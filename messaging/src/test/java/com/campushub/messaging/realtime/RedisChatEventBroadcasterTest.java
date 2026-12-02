package com.campushub.messaging.realtime;

import com.campushub.messaging.event.ChatMessageCreated;
import com.campushub.messaging.vo.ChatMessageView;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class RedisChatEventBroadcasterTest {

    private static final String CHANNEL = "campushub:messaging:chat-events";

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ChatDelivery delivery = mock(ChatDelivery.class);
    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final RedisChatEventBroadcaster broadcaster =
            new RedisChatEventBroadcaster(redis, objectMapper, delivery, CHANNEL);

    @Test
    void publishesToRedisInsteadOfDeliveringLocally() {
        ChatMessageCreated event = event();

        broadcaster.broadcast(event);

        verify(redis).convertAndSend(eq(CHANNEL), anyString());
        // 本机也是订阅者：等 Redis 回推再投递，避免本机推两次
        verify(delivery, never()).deliverLocally(any());
    }

    @Test
    void eventSurvivesTheRedisRoundTrip() {
        ChatMessageCreated event = event();
        broadcaster.broadcast(event);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(eq(CHANNEL), json.capture());

        broadcaster.onMessage(new DefaultMessage(
                CHANNEL.getBytes(StandardCharsets.UTF_8), json.getValue().getBytes(StandardCharsets.UTF_8)), null);

        verify(delivery).deliverLocally(event);
    }

    @Test
    void redisOutageDegradesToLocalDelivery() {
        ChatMessageCreated event = event();
        doThrow(new RedisConnectionFailureException("down")).when(redis).convertAndSend(anyString(), anyString());

        broadcaster.broadcast(event);

        verify(delivery).deliverLocally(event);
    }

    @Test
    void malformedPayloadIsDroppedWithoutKillingTheListener() {
        broadcaster.onMessage(new DefaultMessage(
                CHANNEL.getBytes(StandardCharsets.UTF_8), "not json".getBytes(StandardCharsets.UTF_8)), null);

        verify(delivery, never()).deliverLocally(any());
    }

    static ChatMessageCreated event() {
        UUID buyer = UUID.randomUUID();
        UUID seller = UUID.randomUUID();
        ChatMessageView message = new ChatMessageView(
                UUID.randomUUID(), UUID.randomUUID(), buyer, "hello", "c-1", Instant.parse("2026-12-02T10:15:30.123456Z"));
        assertThat(message.content()).isEqualTo("hello");
        return new ChatMessageCreated(message, List.of(buyer, seller));
    }
}
