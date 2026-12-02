package com.campushub.marketplace.api;

import com.campushub.marketplace.domain.ListingStatus;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Read-only view of a listing that other modules (order, messaging) may depend on.
 * Other modules never touch the {@code Listing} entity directly.
 */
public record ListingSnapshot(
        UUID listingId,
        UUID sellerAccountId,
        String title,
        BigDecimal price,
        String currency,
        ListingStatus status
) {
}
