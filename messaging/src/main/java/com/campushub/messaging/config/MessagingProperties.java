package com.campushub.messaging.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * @param allowedOrigins browser origins allowed to open the WebSocket (CSWSH protection)
 * @param redisRelay     publish chat events through Redis Pub/Sub so every instance can deliver them
 * @param redisChannel   Redis channel name
 */
@ConfigurationProperties(prefix = "campushub.messaging")
public record MessagingProperties(
        @DefaultValue("http://localhost:3000") List<String> allowedOrigins,
        @DefaultValue("true") boolean redisRelay,
        @DefaultValue("campushub:messaging:chat-events") String redisChannel
) {
}
