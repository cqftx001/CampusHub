package com.campushub.messaging.realtime;

import com.campushub.messaging.event.ChatMessageCreated;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * Two "application instances" (each with its own listener container and local
 * delivery) share one real Redis. A message published by instance A must be
 * delivered by both A and B, because the recipient may be connected to either.
 *
 * <p>Runs only when Redis is reachable on localhost:6379 (e.g. {@code docker compose up redis});
 * skipped otherwise so CI without Redis stays green.</p>
 */
@EnabledIf("redisAvailable")
class RedisChatRelayMultiInstanceTest {

    private final String channel = "campushub:test:chat-events:" + UUID.randomUUID();
    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final List<AutoCloseable> resources = new ArrayList<>();

    private RedisChatEventBroadcaster instanceA;
    private ChatDelivery deliveryA;
    private ChatDelivery deliveryB;

    static boolean redisAvailable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", 6379), 300);
            return true;
        } catch (IOException exception) {
            return false;
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        deliveryA = mock(ChatDelivery.class);
        deliveryB = mock(ChatDelivery.class);
        instanceA = startInstance(deliveryA);
        startInstance(deliveryB);
        Thread.sleep(300); // let SUBSCRIBE complete
    }

    @AfterEach
    void tearDown() throws Exception {
        for (AutoCloseable resource : resources.reversed()) {
            resource.close();
        }
    }

    @Test
    void publishOnOneInstanceIsDeliveredByEveryInstance() {
        ChatMessageCreated event = RedisChatEventBroadcasterTest.event();

        instanceA.broadcast(event);

        verify(deliveryA, timeout(3_000)).deliverLocally(event);
        verify(deliveryB, timeout(3_000)).deliverLocally(event);
    }

    private RedisChatEventBroadcaster startInstance(ChatDelivery delivery) {
        LettuceConnectionFactory factory = new LettuceConnectionFactory("localhost", 6379);
        factory.afterPropertiesSet();
        factory.start();
        resources.add(factory::destroy);

        StringRedisTemplate template = new StringRedisTemplate(factory);
        RedisChatEventBroadcaster broadcaster = new RedisChatEventBroadcaster(template, objectMapper, delivery, channel);

        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener(broadcaster, new ChannelTopic(channel));
        container.afterPropertiesSet();
        container.start();
        resources.add(container::destroy);

        return broadcaster;
    }
}
