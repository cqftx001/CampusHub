package com.campushub.app.messaging;

import com.campushub.app.support.MarketplaceFixtures;
import com.campushub.marketplace.domain.Listing;
import com.campushub.marketplace.domain.ListingStatus;
import com.campushub.marketplace.repository.CategoryRepository;
import com.campushub.marketplace.repository.ListingRepository;
import com.campushub.messaging.dto.SendMessageRequest;
import com.campushub.messaging.error.MessagingErrorCode;
import com.campushub.messaging.repository.ConversationRepository;
import com.campushub.messaging.service.ChatService;
import com.campushub.messaging.vo.ChatMessagePageView;
import com.campushub.messaging.vo.ChatMessageView;
import com.campushub.messaging.vo.ConversationView;
import com.campushub.shared.error.BaseException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class ChatServiceIntegrationTest {

    @Autowired private ChatService chatService;
    @Autowired private ConversationRepository conversationRepository;
    @Autowired private ListingRepository listingRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private MarketplaceFixtures fixtures;
    private UUID sellerId;
    private UUID buyerId;
    private Listing listing;

    @BeforeEach
    void setUp() {
        fixtures = new MarketplaceFixtures(listingRepository, categoryRepository, jdbcTemplate);
        sellerId = UUID.randomUUID();
        buyerId = UUID.randomUUID();
        listing = fixtures.activeListing(sellerId, "300.00");
    }

    @AfterEach
    void tearDown() {
        fixtures.cleanUp();
    }

    @Test
    void concurrentContactSellerClicksCollapseIntoOneConversation() throws Exception {
        List<ConversationView> results = race(10, () -> chatService.openConversation(buyerId, listing.getId()));

        assertThat(results).extracting(ConversationView::id).containsOnly(results.getFirst().id());
        assertThat(conversationRepository.findByListingIdAndBuyerAccountId(listing.getId(), buyerId)).isPresent();
        assertThat(results.getFirst().sellerAccountId()).isEqualTo(sellerId);
    }

    @Test
    void sellerCannotOpenConversationOnOwnListing() {
        assertThatThrownBy(() -> chatService.openConversation(sellerId, listing.getId()))
                .isInstanceOf(BaseException.class)
                .extracting(e -> ((BaseException) e).getErrorCode())
                .isEqualTo(MessagingErrorCode.SELF_CONVERSATION);
    }

    @Test
    void withdrawnListingIsNotOpenForNewConversations() {
        Listing loaded = listingRepository.findById(listing.getId()).orElseThrow();
        loaded.changeStatus(ListingStatus.WITHDRAWN);
        listingRepository.saveAndFlush(loaded);

        assertThatThrownBy(() -> chatService.openConversation(buyerId, listing.getId()))
                .extracting(e -> ((BaseException) e).getErrorCode())
                .isEqualTo(MessagingErrorCode.LISTING_NOT_OPEN_FOR_CHAT);
    }

    @Test
    void outsiderCanNeitherReadNorSend() {
        UUID conversationId = chatService.openConversation(buyerId, listing.getId()).id();
        UUID outsider = UUID.randomUUID();

        assertThatThrownBy(() -> chatService.getMessages(outsider, conversationId, null, null, 10))
                .extracting(e -> ((BaseException) e).getErrorCode())
                .isEqualTo(MessagingErrorCode.CONVERSATION_NOT_FOUND);
        assertThatThrownBy(() -> chatService.sendMessage(outsider, conversationId, new SendMessageRequest("hi", null)))
                .extracting(e -> ((BaseException) e).getErrorCode())
                .isEqualTo(MessagingErrorCode.CONVERSATION_NOT_FOUND);
    }

    @Test
    void buyerAndSellerSendingAtTheSameTimeNeverConflict() throws Exception {
        UUID conversationId = chatService.openConversation(buyerId, listing.getId()).id();
        int perSide = 15;

        List<Supplier<ChatMessageView>> sends = new ArrayList<>();
        for (int i = 0; i < perSide; i++) {
            int n = i;
            sends.add(() -> chatService.sendMessage(buyerId, conversationId, new SendMessageRequest("buyer " + n, null)));
            sends.add(() -> chatService.sendMessage(sellerId, conversationId, new SendMessageRequest("seller " + n, null)));
        }

        // 若用实体 setter 更新会话摘要，这里会出现 OptimisticLockException
        List<ChatMessageView> sent = raceAll(sends);

        assertThat(sent).hasSize(perSide * 2);
        ChatMessagePageView history = chatService.getMessages(buyerId, conversationId, null, null, 100);
        assertThat(history.items()).hasSize(perSide * 2);
        assertThat(conversationRepository.findById(conversationId).orElseThrow().getLastMessageAt()).isNotNull();
    }

    @Test
    void cursorPaginationWalksBackwardAndCatchesUpForward() {
        UUID conversationId = chatService.openConversation(buyerId, listing.getId()).id();
        List<ChatMessageView> sent = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            sent.add(chatService.sendMessage(i % 2 == 0 ? sellerId : buyerId, conversationId,
                    new SendMessageRequest("m" + i, null)));
        }

        ChatMessagePageView latest = chatService.getMessages(buyerId, conversationId, null, null, 2);
        assertThat(latest.items()).extracting(ChatMessageView::content).containsExactly("m4", "m5");
        assertThat(latest.hasMore()).isTrue();

        ChatMessagePageView older = chatService.getMessages(buyerId, conversationId, latest.items().getFirst().id(), null, 10);
        assertThat(older.items()).extracting(ChatMessageView::content).containsExactly("m1", "m2", "m3");
        assertThat(older.hasMore()).isFalse();

        // 断线重连：客户端只记得最后看到的 m2，用 after 拉取漏掉的消息
        ChatMessagePageView catchUp = chatService.getMessages(sellerId, conversationId, null, sent.get(1).id(), 10);
        assertThat(catchUp.items()).extracting(ChatMessageView::content).containsExactly("m3", "m4", "m5");
    }

    @Test
    void retryWithSameClientMessageIdDoesNotDuplicate() {
        UUID conversationId = chatService.openConversation(buyerId, listing.getId()).id();

        ChatMessageView first = chatService.sendMessage(buyerId, conversationId, new SendMessageRequest("still available?", "c-1"));
        ChatMessageView retry = chatService.sendMessage(buyerId, conversationId, new SendMessageRequest("still available?", "c-1"));

        assertThat(retry.id()).isEqualTo(first.id());
        assertThat(chatService.getMessages(buyerId, conversationId, null, null, 10).items()).hasSize(1);
    }

    // --- helper ---

    private static <T> List<T> race(int callers, Supplier<T> call) throws Exception {
        List<Supplier<T>> calls = new ArrayList<>();
        for (int i = 0; i < callers; i++) {
            calls.add(call);
        }
        return raceAll(calls);
    }

    private static <T> List<T> raceAll(List<Supplier<T>> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<T> results = new ConcurrentLinkedQueue<>();
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Supplier<T> call : calls) {
                futures.add(pool.submit(() -> {
                    start.await();
                    results.add(call.get());
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS); // rethrows any failure
            }
        } finally {
            pool.shutdownNow();
        }
        return List.copyOf(results);
    }
}
