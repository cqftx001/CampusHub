package com.campushub.messaging.service.impl;

import com.campushub.marketplace.api.ListingDirectory;
import com.campushub.marketplace.api.ListingSnapshot;
import com.campushub.marketplace.domain.ListingStatus;
import com.campushub.messaging.domain.ChatMessage;
import com.campushub.messaging.domain.Conversation;
import com.campushub.messaging.dto.SendMessageRequest;
import com.campushub.messaging.error.MessagingErrorCode;
import com.campushub.messaging.error.MessagingException;
import com.campushub.messaging.event.ChatMessageCreated;
import com.campushub.messaging.repository.ChatMessageRepository;
import com.campushub.messaging.repository.ConversationRepository;
import com.campushub.messaging.service.ChatService;
import com.campushub.messaging.vo.ChatMessagePageView;
import com.campushub.messaging.vo.ChatMessageView;
import com.campushub.messaging.vo.ConversationPageView;
import com.campushub.messaging.vo.ConversationView;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class ChatServiceImpl implements ChatService {

    private static final int MAXIMUM_PAGE_SIZE = 100;
    private static final Set<ListingStatus> OPEN_FOR_CHAT = Set.of(ListingStatus.ACTIVE, ListingStatus.RESERVED);

    private final ConversationRepository conversationRepository;
    private final ChatMessageRepository messageRepository;
    private final ListingDirectory listingDirectory;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactionTemplate;

    public ChatServiceImpl(
            ConversationRepository conversationRepository,
            ChatMessageRepository messageRepository,
            ListingDirectory listingDirectory,
            ApplicationEventPublisher events,
            PlatformTransactionManager transactionManager
    ) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.listingDirectory = listingDirectory;
        this.events = events;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /*
     * 不加 @Transactional：插入冲突后 Hibernate Session 已不可用，
     * 所以“尝试插入”和“冲突后回读”必须是两个独立事务。
     */
    @Override
    public ConversationView openConversation(UUID buyerAccountId, UUID listingId) {
        Objects.requireNonNull(buyerAccountId, "Buyer account ID cannot be null");
        Objects.requireNonNull(listingId, "Listing ID cannot be null");

        try {
            return transactionTemplate.execute(status -> createIfAbsent(buyerAccountId, listingId));
        } catch (DataIntegrityViolationException raceLost) {
            // 并发“联系卖家”：唯一约束 (listing_id, buyer_account_id) 只放行一个，另一个回读即可
            return transactionTemplate.execute(status -> conversationRepository
                    .findByListingIdAndBuyerAccountId(listingId, buyerAccountId)
                    .map(ConversationView::from)
                    .orElseThrow(() -> raceLost));
        }
    }

    private ConversationView createIfAbsent(UUID buyerAccountId, UUID listingId) {
        var existing = conversationRepository.findByListingIdAndBuyerAccountId(listingId, buyerAccountId);
        if (existing.isPresent()) {
            return ConversationView.from(existing.get());
        }

        ListingSnapshot listing = listingDirectory.findListing(listingId)
                .orElseThrow(() -> new MessagingException(MessagingErrorCode.LISTING_NOT_FOUND));

        if (listing.sellerAccountId().equals(buyerAccountId)) {
            throw new MessagingException(MessagingErrorCode.SELF_CONVERSATION);
        }
        if (!OPEN_FOR_CHAT.contains(listing.status())) {
            throw new MessagingException(MessagingErrorCode.LISTING_NOT_OPEN_FOR_CHAT);
        }

        Conversation conversation = new Conversation(
                listingId, buyerAccountId, listing.sellerAccountId(), listing.title());
        return ConversationView.from(conversationRepository.saveAndFlush(conversation));
    }

    @Override
    @Transactional(readOnly = true)
    public ConversationPageView listConversations(UUID accountId, int page, int size) {
        Objects.requireNonNull(accountId, "Account ID cannot be null");
        if (page < 0 || size < 1 || size > 50) {
            throw new MessagingException(MessagingErrorCode.INVALID_MESSAGE_QUERY, "Page must be >= 0 and size between 1 and 50");
        }

        Page<Conversation> result = conversationRepository.findForParticipant(accountId, PageRequest.of(page, size));
        return new ConversationPageView(
                result.getContent().stream().map(ConversationView::from).toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasNext()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public ChatMessagePageView getMessages(UUID accountId, UUID conversationId, UUID before, UUID after, int size) {
        Conversation conversation = findParticipantConversation(accountId, conversationId);

        if (before != null && after != null) {
            throw new MessagingException(MessagingErrorCode.INVALID_MESSAGE_QUERY, "Use either before or after, not both");
        }
        if (size < 1 || size > MAXIMUM_PAGE_SIZE) {
            throw new MessagingException(MessagingErrorCode.INVALID_MESSAGE_QUERY, "Size must be between 1 and 100");
        }

        // 多取一条用来判断 hasMore，省掉 count 查询
        PageRequest limit = PageRequest.of(0, size + 1);
        List<ChatMessage> rows;
        boolean newestFirst;

        if (after != null) {
            ChatMessage cursor = findCursor(conversation, after);
            rows = messageRepository.findAfter(conversation.getId(), cursor.getCreatedAt(), cursor.getId(), limit);
            newestFirst = false;
        } else if (before != null) {
            ChatMessage cursor = findCursor(conversation, before);
            rows = messageRepository.findBefore(conversation.getId(), cursor.getCreatedAt(), cursor.getId(), limit);
            newestFirst = true;
        } else {
            rows = messageRepository.findLatest(conversation.getId(), limit);
            newestFirst = true;
        }

        boolean hasMore = rows.size() > size;
        List<ChatMessage> page = new ArrayList<>(hasMore ? rows.subList(0, size) : rows);
        if (newestFirst) {
            Collections.reverse(page);
        }

        return new ChatMessagePageView(page.stream().map(ChatMessageView::from).toList(), hasMore);
    }

    @Override
    @Transactional
    public ChatMessageView sendMessage(UUID senderAccountId, UUID conversationId, SendMessageRequest request) {
        Objects.requireNonNull(request, "Send message request cannot be null");
        Conversation conversation = findParticipantConversation(senderAccountId, conversationId);

        ChatMessage message;
        try {
            message = new ChatMessage(conversation.getId(), senderAccountId, request.content(), request.clientMessageId());
        } catch (IllegalArgumentException exception) {
            throw new MessagingException(MessagingErrorCode.INVALID_MESSAGE, exception.getMessage());
        }

        // 幂等：客户端超时重发，同一 clientMessageId 直接返回第一次的结果，不重复推送
        if (message.getClientMessageId() != null) {
            var duplicate = messageRepository.findByConversationIdAndSenderAccountIdAndClientMessageId(
                    conversation.getId(), senderAccountId, message.getClientMessageId());
            if (duplicate.isPresent()) {
                return ChatMessageView.from(duplicate.get());
            }
        }

        ChatMessage saved = messageRepository.saveAndFlush(message);
        conversationRepository.recordLastMessage(conversation.getId(), saved.getCreatedAt(), Conversation.previewOf(saved));

        ChatMessageView view = ChatMessageView.from(saved);
        // 只发布事件；真正推送在 AFTER_COMMIT 之后（见 ChatMessageRelay），保证“推出去的消息一定已落库”
        events.publishEvent(new ChatMessageCreated(
                view, List.of(conversation.getBuyerAccountId(), conversation.getSellerAccountId())));
        return view;
    }

    // --- helper ---

    private Conversation findParticipantConversation(UUID accountId, UUID conversationId) {
        Objects.requireNonNull(accountId, "Account ID cannot be null");
        Objects.requireNonNull(conversationId, "Conversation ID cannot be null");

        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new MessagingException(MessagingErrorCode.CONVERSATION_NOT_FOUND));

        // 非参与者一律 404，不暴露会话是否存在
        if (!conversation.isParticipant(accountId)) {
            throw new MessagingException(MessagingErrorCode.CONVERSATION_NOT_FOUND);
        }
        return conversation;
    }

    private ChatMessage findCursor(Conversation conversation, UUID messageId) {
        return messageRepository.findById(messageId)
                .filter(message -> message.getConversationId().equals(conversation.getId()))
                .orElseThrow(() -> new MessagingException(MessagingErrorCode.INVALID_MESSAGE_QUERY, "Unknown cursor message"));
    }
}
