package com.campushub.messaging.vo;

import com.campushub.messaging.domain.ChatMessage;

import java.time.Instant;
import java.util.UUID;

/** Same shape for REST history and WebSocket push, so the client dedupes by {@code id}. */
public record ChatMessageView(
        UUID id,
        UUID conversationId,
        UUID senderAccountId,
        String content,
        String clientMessageId,
        Instant createdAt
) {

    public static ChatMessageView from(ChatMessage message) {
        return new ChatMessageView(
                message.getId(),
                message.getConversationId(),
                message.getSenderAccountId(),
                message.getContent(),
                message.getClientMessageId(),
                message.getCreatedAt()
        );
    }
}
