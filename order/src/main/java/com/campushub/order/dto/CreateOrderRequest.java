package com.campushub.order.dto;

import com.campushub.order.domain.PurchaseOrder;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateOrderRequest(
        @NotNull(message = "Listing ID is required")
        UUID listingId,

        @Size(max = PurchaseOrder.MAXIMUM_PICKUP_NOTE_LENGTH, message = "Pickup note cannot exceed 500 characters")
        String pickupNote
) {
}
