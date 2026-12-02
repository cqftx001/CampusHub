package com.campushub.order.vo;

import com.campushub.order.domain.CancelReason;
import com.campushub.order.domain.OrderStatus;
import com.campushub.order.domain.PurchaseOrder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OrderView(
        UUID id,
        UUID listingId,
        UUID buyerAccountId,
        UUID sellerAccountId,
        String listingTitle,
        BigDecimal price,
        String currency,
        OrderStatus status,
        String pickupNote,
        UUID cancelledByAccountId,
        CancelReason cancelReason,
        Instant expiresAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {

    public static OrderView from(PurchaseOrder order) {
        return new OrderView(
                order.getId(),
                order.getListingId(),
                order.getBuyerAccountId(),
                order.getSellerAccountId(),
                order.getListingTitle(),
                order.getPrice(),
                order.getCurrency(),
                order.getStatus(),
                order.getPickupNote(),
                order.getCancelledByAccountId(),
                order.getCancelReason(),
                order.getExpiresAt(),
                order.getVersion(),
                order.getCreatedAt(),
                order.getUpdatedAt()
        );
    }
}
