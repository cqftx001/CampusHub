package com.campushub.marketplace.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Public, read-only lookup used by other modules.
 */
public interface ListingDirectory {

    Optional<ListingSnapshot> findListing(UUID listingId);
}
