package com.campushub.messaging.config;

import com.campushub.messaging.realtime.StompAuthChannelInterceptor;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP over WebSocket with Spring's in-memory simple broker.
 *
 * <p>Why not a full external STOMP broker relay (RabbitMQ/ActiveMQ)? The
 * simple broker plus Redis Pub/Sub fan-out covers multi-instance delivery for
 * campus-scale traffic with infrastructure the project already runs.</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSocketMessageBroker
public class WebSocketConfiguration implements WebSocketMessageBrokerConfigurer, DisposableBean {

    private final StompAuthChannelInterceptor authInterceptor;
    private final MessagingProperties properties;
    private final ThreadPoolTaskScheduler heartbeatScheduler;

    public WebSocketConfiguration(StompAuthChannelInterceptor authInterceptor, MessagingProperties properties) {
        this.authInterceptor = authInterceptor;
        this.properties = properties;

        // 不注册成 Bean：避免一个全局 TaskScheduler 影响 Spring Boot 的其它自动配置
        this.heartbeatScheduler = new ThreadPoolTaskScheduler();
        this.heartbeatScheduler.setPoolSize(1);
        this.heartbeatScheduler.setThreadNamePrefix("ws-heartbeat-");
        this.heartbeatScheduler.initialize();
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns(properties.allowedOrigins().toArray(String[]::new));
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue")
                // 心跳：及时发现半开连接（手机切后台、NAT 超时）
                .setHeartbeatValue(new long[]{10_000, 10_000})
                .setTaskScheduler(heartbeatScheduler);
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authInterceptor);
    }

    @Override
    public void destroy() {
        heartbeatScheduler.shutdown();
    }
}
