package com.campushub.order.domain;

import com.campushub.order.error.OrderErrorCode;
import com.campushub.order.error.OrderException;
import com.campushub.shared.base.BaseEntity;
import com.campushub.shared.utils.TextNormalizer;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 状态机 / State machine:
 * <pre>
 *   (create) ──► RESERVED ──complete (seller)──► COMPLETED
 *                    │
 *                    ├──cancel (buyer|seller)──► CANCELLED (reason BUYER / SELLER)
 *                    │
 *                    └──expire (定时任务, now > expiresAt)──► CANCELLED (reason TIMEOUT)
 * </pre>
 * COMPLETED 与 CANCELLED 都是终态。
 */
@Entity
@Table(name = "orders", schema = "ordering")
public class PurchaseOrder extends BaseEntity {

    public static final int MAXIMUM_PICKUP_NOTE_LENGTH = 500;

    @Column(name = "listing_id", nullable = false, updatable = false)
    private UUID listingId;

    /**
     * Equals {@link #listingId} only while RESERVED; NULL otherwise.
     * Backed by a UNIQUE constraint: at most one live reservation per listing.
     */
    @Column(name = "active_listing_id")
    private UUID activeListingId;

    @Column(name = "buyer_account_id", nullable = false, updatable = false)
    private UUID buyerAccountId;

    @Column(name = "seller_account_id", nullable = false, updatable = false)
    private UUID sellerAccountId;

    // 订单保存商品快照：商品之后改价/改标题，不影响历史订单
    @Column(name = "listing_title", nullable = false, updatable = false, length = 160)
    private String listingTitle;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OrderStatus status;

    @Column(name = "pickup_note", length = MAXIMUM_PICKUP_NOTE_LENGTH, updatable = false)
    private String pickupNote;

    @Column(name = "cancelled_by_account_id")
    private UUID cancelledByAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_reason", length = 32)
    private CancelReason cancelReason;

    /** 预占到期时间：超过这个时间还是 RESERVED，就会被定时任务自动取消。 */
    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    protected PurchaseOrder() {
    }

    public PurchaseOrder(
            UUID listingId,
            UUID buyerAccountId,
            UUID sellerAccountId,
            String listingTitle,
            BigDecimal price,
            String currency,
            String pickupNote,
            Instant expiresAt
    ) {
        this.listingId = Objects.requireNonNull(listingId, "Listing ID cannot be null");
        this.buyerAccountId = Objects.requireNonNull(buyerAccountId, "Buyer account ID cannot be null");
        this.sellerAccountId = Objects.requireNonNull(sellerAccountId, "Seller account ID cannot be null");
        this.listingTitle = Objects.requireNonNull(listingTitle, "Listing title cannot be null");
        this.price = Objects.requireNonNull(price, "Price cannot be null");
        this.currency = Objects.requireNonNull(currency, "Currency cannot be null");
        this.pickupNote = TextNormalizer.stripToNull(pickupNote);
        this.expiresAt = Objects.requireNonNull(expiresAt, "Expires at cannot be null");
        this.status = OrderStatus.RESERVED;
        this.activeListingId = listingId;
    }

    public boolean isParticipant(UUID accountId) {
        return buyerAccountId.equals(accountId) || sellerAccountId.equals(accountId);
    }

    /** Buyer or seller may cancel a live reservation. */
    public void cancel(UUID actorAccountId) {
        requireParticipant(actorAccountId);
        requireReserved();

        status = OrderStatus.CANCELLED;
        cancelledByAccountId = actorAccountId;
        cancelReason = buyerAccountId.equals(actorAccountId) ? CancelReason.BUYER : CancelReason.SELLER;
        activeListingId = null;
    }

    /** 还在预占中，并且已经过了到期时间。 */
    public boolean isExpired(Instant now) {
        return status == OrderStatus.RESERVED && expiresAt.isBefore(now);
    }

    /** Called by the expiry job, not by a user, so there is no actor. */
    public void expire(Instant now) {
        if (!isExpired(now)) {
            throw new OrderException(OrderErrorCode.INVALID_ORDER_TRANSITION);
        }

        status = OrderStatus.CANCELLED;
        cancelledByAccountId = null;
        cancelReason = CancelReason.TIMEOUT;
        activeListingId = null;
    }

    /** Only the seller confirms the in-person hand-off. */
    public void complete(UUID actorAccountId) {
        requireParticipant(actorAccountId);

        if (!sellerAccountId.equals(actorAccountId)) {
            throw new OrderException(OrderErrorCode.ONLY_SELLER_CAN_COMPLETE);
        }

        requireReserved();

        status = OrderStatus.COMPLETED;
        activeListingId = null;
    }

    private void requireParticipant(UUID accountId) {
        if (!isParticipant(accountId)) {
            // 对非参与者返回 404 而非 403，避免泄露订单是否存在
            throw new OrderException(OrderErrorCode.ORDER_NOT_FOUND);
        }
    }

    private void requireReserved() {
        if (status != OrderStatus.RESERVED) {
            throw new OrderException(OrderErrorCode.INVALID_ORDER_TRANSITION);
        }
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

    public BigDecimal getPrice() {
        return price;
    }

    public String getCurrency() {
        return currency;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public String getPickupNote() {
        return pickupNote;
    }

    public UUID getCancelledByAccountId() {
        return cancelledByAccountId;
    }

    public CancelReason getCancelReason() {
        return cancelReason;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
