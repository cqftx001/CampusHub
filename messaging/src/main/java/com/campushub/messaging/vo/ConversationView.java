package com.campushub.messaging.vo;

import com.campushub.messaging.domain.Conversation;

import java.time.Instant;
import java.util.UUID;

public record ConversationView(
        UUID id,
        UUID listingId,
        String listingTitle,
        UUID buyerAccountId,
        UUID sellerAccountId,
        Instant lastMessageAt,
        String lastMessagePreview,
        Instant createdAt
) {

    public static ConversationView from(Conversation conversation) {
        return new ConversationView(
                conversation.getId(),
                conversation.getListingId(),
                conversation.getListingTitle(),
                conversation.getBuyerAccountId(),
                conversation.getSellerAccountId(),
                conversation.getLastMessageAt(),
                conversation.getLastMessagePreview(),
                conversation.getCreatedAt()
        );
    }
}
