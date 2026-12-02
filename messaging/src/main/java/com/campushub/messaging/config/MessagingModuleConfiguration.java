package com.campushub.messaging.config;

import com.campushub.messaging.domain.Conversation;
import com.campushub.messaging.realtime.ChatDelivery;
import com.campushub.messaging.realtime.ChatEventBroadcaster;
import com.campushub.messaging.realtime.LocalChatEventBroadcaster;
import com.campushub.messaging.realtime.RedisChatEventBroadcaster;
import com.campushub.messaging.repository.ConversationRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration(proxyBeanMethods = false)
@EntityScan(basePackageClasses = Conversation.class)
@EnableJpaRepositories(basePackageClasses = ConversationRepository.class)
@EnableConfigurationProperties(MessagingProperties.class)
public class MessagingModuleConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "campushub.messaging", name = "redis-relay", havingValue = "true", matchIfMissing = true)
    public RedisChatEventBroadcaster redisChatEventBroadcaster(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            ChatDelivery delivery,
            MessagingProperties properties
    ) {
        return new RedisChatEventBroadcaster(redis, objectMapper, delivery, properties.redisChannel());
    }

    @Bean
    @ConditionalOnProperty(prefix = "campushub.messaging", name = "redis-relay", havingValue = "true", matchIfMissing = true)
    public RedisMessageListenerContainer chatEventListenerContainer(
            RedisConnectionFactory connectionFactory,
            RedisChatEventBroadcaster broadcaster,
            MessagingProperties properties
    ) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(broadcaster, new ChannelTopic(properties.redisChannel()));
        return container;
    }

    @Bean
    @ConditionalOnProperty(prefix = "campushub.messaging", name = "redis-relay", havingValue = "false")
    public ChatEventBroadcaster localChatEventBroadcaster(ChatDelivery delivery) {
        return new LocalChatEventBroadcaster(delivery);
    }
}
