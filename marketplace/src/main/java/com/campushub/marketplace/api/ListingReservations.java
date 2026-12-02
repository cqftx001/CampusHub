package com.campushub.marketplace.api;

import java.util.UUID;

/**
 * Listing state transitions driven by the order module.
 *
 * <p>Every method must run inside the caller's transaction
 * ({@code Propagation.MANDATORY}) so that the listing row and the order row
 * commit or roll back together.</p>
 *
 * <p>Lock ordering: callers must call {@link #lockForUpdate(UUID)} before
 * touching any order row of the same listing. Always locking listing → order
 * keeps concurrent reserve / cancel / complete flows deadlock-free.</p>
 */
public interface ListingReservations {

    /**
     * Takes a row-level write lock ({@code SELECT ... FOR UPDATE}) on the
     * listing and returns its current state. Concurrent callers for the same
     * listing queue up here until the holder commits or rolls back.
     */
    ListingSnapshot lockForUpdate(UUID listingId);

    /** ACTIVE → RESERVED. The listing must already be locked. */
    ListingSnapshot reserve(UUID listingId, UUID buyerAccountId);

    /** RESERVED → ACTIVE (order cancelled). The listing must already be locked. */
    void releaseReservation(UUID listingId);

    /** RESERVED → SOLD (hand-off completed). The listing must already be locked. */
    void markSold(UUID listingId);
}
