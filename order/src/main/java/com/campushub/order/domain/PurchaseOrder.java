package com.campushub.order.domain;

import com.campushub.shared.base.BaseEntity;
import com.campushub.shared.utils.TextNormalizer;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "orders", schema = "ordering")
public class PurchaseOrder extends BaseEntity {

    @Column(name = "listing_id", nullable = false, updatable = false)
    private UUID listingId;

    @Column(name = "buyer_account_id", nullable = false, updatable = false)
    private UUID buyerAccountId;

    @Column(name = "seller_account_id", nullable = false, updatable = false)
    private UUID sellerAccountId;

    @Column(name = "listing_title", nullable = false, updatable = false, length = 160)
    private String listingTitle;

    // 订单保存商品快照
    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OrderStatus status;

    @Column(name = "pickup_note", length = 500, updatable = false)
    private String pickupNote;

    protected PurchaseOrder() {
    }

    public PurchaseOrder(
        UUID listingID,
        UUID buyerAccountId,
        UUID sellerAccountId,
        String listingTitle,
        BigDecimal price,
        String currency,
        String pickupNote
    ){
        this.listingId = listingID;
        this.buyerAccountId = buyerAccountId;
        this.sellerAccountId = sellerAccountId;
        this.listingTitle = listingTitle;
        this.price = price;
        this.currency = currency;
        this.pickupNote = TextNormalizer.stripToNull(pickupNote);
        this.status = OrderStatus.RESERVED;
    }

}
