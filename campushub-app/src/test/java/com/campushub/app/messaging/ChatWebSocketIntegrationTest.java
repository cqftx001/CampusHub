package com.campushub.app.messaging;

import com.campushub.app.support.MarketplaceFixtures;
import com.campushub.marketplace.domain.Listing;
import com.campushub.marketplace.repository.CategoryRepository;
import com.campushub.marketplace.repository.ListingRepository;
import com.campushub.messaging.dto.SendMessageRequest;
import com.campushub.messaging.service.ChatService;
import com.campushub.shared.security.AuthenticatedAccount;
import com.campushub.shared.security.BearerTokenAuthenticator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * End-to-end over a real WebSocket on a random port:
 * STOMP CONNECT auth → SUBSCRIBE /user/queue/messages → SEND → DB commit → push.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ChatWebSocketIntegrationTest {

    private static final long WAIT_SECONDS = 5;

    @LocalServerPort private int port;

    @MockBean private BearerTokenAuthenticator authenticator;

    @Autowired private ChatService chatService;
    @Autowired private ListingRepository listingRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MarketplaceFixtures fixtures;
    private WebSocketStompClient stompClient;
    private final List<StompSession> sessions = new ArrayList<>();

    private UUID buyerId;
    private UUID sellerId;
    private UUID outsiderId;
    private UUID conversationId;

    @BeforeEach
    void setUp() {
        fixtures = new MarketplaceFixtures(listingRepository, categoryRepository, jdbcTemplate);
        buyerId = UUID.randomUUID();
        sellerId = UUID.randomUUID();
        outsiderId = UUID.randomUUID();

        when(authenticator.authenticate(anyString())).thenReturn(Optional.empty());
        token("buyer-token", buyerId);
        token("seller-token", sellerId);
        token("outsider-token", outsiderId);

        Listing listing = fixtures.activeListing(sellerId, "45.00");
        conversationId = chatService.openConversation(buyerId, listing.getId()).id();

        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        stompClient.setMessageConverter(new MappingJackson2MessageConverter());
    }

    @AfterEach
    void tearDown() {
        sessions.forEach(session -> {
            if (session.isConnected()) {
                session.disconnect();
            }
        });
        stompClient.stop();
        fixtures.cleanUp();
    }

    @Test
    void messageSentOverStompReachesBothParticipantsButNotOutsiders() throws Exception {
        StompSession buyer = connect("buyer-token");
        StompSession seller = connect("seller-token");
        StompSession outsider = connect("outsider-token");

        BlockingQueue<Map<String, Object>> buyerInbox = subscribe(buyer, "/user/queue/messages");
        BlockingQueue<Map<String, Object>> sellerInbox = subscribe(seller, "/user/queue/messages");
        BlockingQueue<Map<String, Object>> outsiderInbox = subscribe(outsider, "/user/queue/messages");
        settle();

        buyer.send("/app/conversations/" + conversationId + "/messages",
                new SendMessageRequest("Is the desk still available?", "c-42"));

        Map<String, Object> received = sellerInbox.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(received).isNotNull();
        assertThat(received.get("content")).isEqualTo("Is the desk still available?");
        assertThat(received.get("senderAccountId")).isEqualTo(buyerId.toString());
        assertThat(received.get("conversationId")).isEqualTo(conversationId.toString());

        // 发送者自己也收到（多端同步），同一 id
        Map<String, Object> echo = buyerInbox.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(echo).isNotNull();
        assertThat(echo.get("id")).isEqualTo(received.get("id"));

        assertThat(outsiderInbox.poll(1, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void messageSentOverRestIsAlsoPushedInRealTime() throws Exception {
        StompSession seller = connect("seller-token");
        BlockingQueue<Map<String, Object>> sellerInbox = subscribe(seller, "/user/queue/messages");
        settle();

        chatService.sendMessage(buyerId, conversationId, new SendMessageRequest("sent via REST", null));

        Map<String, Object> received = sellerInbox.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(received).isNotNull();
        assertThat(received.get("content")).isEqualTo("sent via REST");
    }

    @Test
    void outsiderSendingIntoConversationGetsErrorAndNothingIsStored() throws Exception {
        StompSession outsider = connect("outsider-token");
        BlockingQueue<Map<String, Object>> errors = subscribe(outsider, "/user/queue/errors");
        settle();

        outsider.send("/app/conversations/" + conversationId + "/messages", new SendMessageRequest("spam", null));

        Map<String, Object> error = errors.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        assertThat(error).isNotNull();
        assertThat(error.get("code")).isEqualTo("MESSAGING_1001");
        assertThat(outsider.isConnected()).isTrue();
        assertThat(chatService.getMessages(buyerId, conversationId, null, null, 10).items()).isEmpty();
    }

    @Test
    void connectWithoutValidTokenIsRejected() {
        assertThatThrownBy(() -> connect("forged-token")).isInstanceOf(ExecutionException.class);
        assertThatThrownBy(() -> connect(null)).isInstanceOf(ExecutionException.class);
    }

    @Test
    void subscribingOutsideOwnUserQueueClosesTheSession() throws Exception {
        StompSession outsider = connect("outsider-token");

        // 试图直接订阅 broker 目的地偷听
        outsider.subscribe("/queue/messages-user" + sellerId, new MapFrameHandler(new LinkedBlockingQueue<>()));

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS);
        while (outsider.isConnected() && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
        assertThat(outsider.isConnected()).isFalse();
    }

    // --- helper ---

    private void token(String token, UUID accountId) {
        when(authenticator.authenticate(token))
                .thenReturn(Optional.of(new AuthenticatedAccount(accountId, UUID.randomUUID(), Set.of("USER"))));
    }

    private StompSession connect(String token) throws Exception {
        StompHeaders connectHeaders = new StompHeaders();
        if (token != null) {
            connectHeaders.add("Authorization", "Bearer " + token);
        }
        StompSession session = stompClient
                .connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), connectHeaders,
                        new StompSessionHandlerAdapter() {
                        })
                .get(WAIT_SECONDS, TimeUnit.SECONDS);
        sessions.add(session);
        return session;
    }

    private static BlockingQueue<Map<String, Object>> subscribe(StompSession session, String destination) {
        BlockingQueue<Map<String, Object>> inbox = new LinkedBlockingQueue<>();
        session.subscribe(destination, new MapFrameHandler(inbox));
        return inbox;
    }

    /** SUBSCRIBE has no receipt by default; give the broker a moment to register it. */
    private static void settle() throws InterruptedException {
        Thread.sleep(200);
    }

    private record MapFrameHandler(BlockingQueue<Map<String, Object>> inbox) implements StompFrameHandler {

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return Map.class;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void handleFrame(StompHeaders headers, Object payload) {
            inbox.add((Map<String, Object>) payload);
        }
    }
}
