package com.campushub.messaging.domain;

import com.campushub.shared.base.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "conversations", schema = "messaging")
public class Conversation extends BaseEntity {

    private static final int PREVIEW_LENGTH = 120;

    @Column(name = "listing_id", nullable = false, updatable = false)
    private UUID listingId;

    @Column(name = "buyer_account_id", nullable = false, updatable = false)
    private UUID buyerAccountId;

    @Column(name = "seller_account_id", nullable = false, updatable = false)
    private UUID sellerAccountId;

    @Column(name = "listing_title", nullable = false, updatable = false, length = 160)
    private String listingTitle;

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    @Column(name = "last_message_preview", length = PREVIEW_LENGTH)
    private String lastMessagePreview;

    protected Conversation() {
    }

    public Conversation(UUID listingId, UUID buyerAccountId, UUID sellerAccountId, String listingTitle) {
        this.listingId = Objects.requireNonNull(listingId);
        this.buyerAccountId = Objects.requireNonNull(buyerAccountId);
        this.sellerAccountId = Objects.requireNonNull(sellerAccountId);
        this.listingTitle = Objects.requireNonNull(listingTitle);
    }

    public boolean isParticipant(UUID accountId) {
        return buyerAccountId.equals(accountId) || sellerAccountId.equals(accountId);
    }

    public static String previewOf(ChatMessage message) {
        String content = message.getContent();
        return content.length() <= PREVIEW_LENGTH ? content : content.substring(0, PREVIEW_LENGTH);
    }

    public UUID getListingId() {
        return listingId;
    }

    public UUID getBuyerAccountId() {
        return buyerAccountId;
    }

    public UUID getSellerAccountId() {
        return sellerAccountId;
    }

    public String getListingTitle() {
        return listingTitle;
    }

    public Instant getLastMessageAt() {
        return lastMessageAt;
    }

    public String getLastMessagePreview() {
        return lastMessagePreview;
    }
}
