package com.campushub.messaging.realtime;

import com.campushub.messaging.event.ChatMessageCreated;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.IOException;

/**
 * Multi-instance fan-out over Redis Pub/Sub.
 *
 * <pre>
 *  instance A: commit → PUBLISH campushub:messaging:chat-events {json}
 *                              │
 *          ┌───────────────────┼───────────────────┐
 *     instance A          instance B          instance C     (all SUBSCRIBEd)
 *     deliverLocally      deliverLocally      deliverLocally
 * </pre>
 *
 * <p>Pub/Sub is fire-and-forget (at-most-once, no persistence, no replay).
 * That is acceptable because the database already holds the message: a client
 * that missed a push catches up with {@code GET .../messages?after=}. If
 * guaranteed delivery were required, Redis Streams with consumer groups would
 * be the next step.</p>
 */
public class RedisChatEventBroadcaster implements ChatEventBroadcaster, MessageListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisChatEventBroadcaster.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final ChatDelivery delivery;
    private final String channel;

    public RedisChatEventBroadcaster(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            ChatDelivery delivery,
            String channel
    ) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.delivery = delivery;
        this.channel = channel;
    }

    @Override
    public void broadcast(ChatMessageCreated event) {
        try {
            redis.convertAndSend(channel, objectMapper.writeValueAsString(event));
        } catch (JsonProcessingException | DataAccessException exception) {
            // 消息已落库，Redis 故障只影响实时性：降级为只推本机，其它实例的用户靠拉取补齐
            LOGGER.warn("Redis chat relay unavailable, delivering locally only; messageId={}",
                    event.message().id(), exception);
            delivery.deliverLocally(event);
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            ChatMessageCreated event = objectMapper.readValue(message.getBody(), ChatMessageCreated.class);
            delivery.deliverLocally(event);
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("Dropping malformed chat event from Redis", exception);
        }
    }
}
