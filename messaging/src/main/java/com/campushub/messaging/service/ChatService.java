package com.campushub.messaging.service;

import com.campushub.messaging.dto.SendMessageRequest;
import com.campushub.messaging.vo.ChatMessagePageView;
import com.campushub.messaging.vo.ChatMessageView;
import com.campushub.messaging.vo.ConversationPageView;
import com.campushub.messaging.vo.ConversationView;

import java.util.UUID;

public interface ChatService {

    /** Get-or-create the buyer's conversation for a listing. */
    ConversationView openConversation(UUID buyerAccountId, UUID listingId);

    ConversationPageView listConversations(UUID accountId, int page, int size);

    ChatMessagePageView getMessages(UUID accountId, UUID conversationId, UUID before, UUID after, int size);

    ChatMessageView sendMessage(UUID senderAccountId, UUID conversationId, SendMessageRequest request);
}
