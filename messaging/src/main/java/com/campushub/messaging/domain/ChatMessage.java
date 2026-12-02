package com.campushub.messaging.domain;

import com.campushub.shared.base.BaseEntity;
import com.campushub.shared.utils.TextNormalizer;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "messages", schema = "messaging")
public class ChatMessage extends BaseEntity {

    public static final int MAXIMUM_CONTENT_LENGTH = 2_000;
    public static final int MAXIMUM_CLIENT_MESSAGE_ID_LENGTH = 64;

    @Column(name = "conversation_id", nullable = false, updatable = false)
    private UUID conversationId;

    @Column(name = "sender_account_id", nullable = false, updatable = false)
    private UUID senderAccountId;

    @Column(nullable = false, updatable = false, length = MAXIMUM_CONTENT_LENGTH)
    private String content;

    @Column(name = "client_message_id", updatable = false, length = MAXIMUM_CLIENT_MESSAGE_ID_LENGTH)
    private String clientMessageId;

    protected ChatMessage() {
    }

    public ChatMessage(UUID conversationId, UUID senderAccountId, String content, String clientMessageId) {
        this.conversationId = Objects.requireNonNull(conversationId);
        this.senderAccountId = Objects.requireNonNull(senderAccountId);

        String normalized = TextNormalizer.stripToNull(content);
        if (normalized == null) {
            throw new IllegalArgumentException("Message content cannot be empty");
        }
        if (normalized.length() > MAXIMUM_CONTENT_LENGTH) {
            throw new IllegalArgumentException("Message content exceeds maximum length");
        }
        this.content = normalized;

        String key = TextNormalizer.stripToNull(clientMessageId);
        if (key != null && key.length() > MAXIMUM_CLIENT_MESSAGE_ID_LENGTH) {
            throw new IllegalArgumentException("Client message ID exceeds maximum length");
        }
        this.clientMessageId = key;
    }

    public UUID getConversationId() {
        return conversationId;
    }

    public UUID getSenderAccountId() {
        return senderAccountId;
    }

    public String getContent() {
        return content;
    }

    public String getClientMessageId() {
        return clientMessageId;
    }
}
