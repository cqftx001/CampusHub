# Order Module

Reservation → in-person hand-off for marketplace listings. No payment.

```
(create) ──► RESERVED ──complete (seller)──► COMPLETED   listing: RESERVED → SOLD
                │
                └──cancel (buyer|seller)──► CANCELLED     listing: RESERVED → ACTIVE
```

## How double booking is prevented

1. **Row lock on the listing.** `OrderServiceImpl.reserve` first calls
   `ListingReservations.lockForUpdate`, which issues `SELECT … FOR NO KEY UPDATE`
   on PostgreSQL. Concurrent reservations of the same listing queue on that row;
   the first commits `RESERVED`, the others then read `RESERVED` and fail with a
   clean `409`.
2. **Database backstop.** `orders.active_listing_id` equals `listing_id` only while
   an order is `RESERVED` and is `NULL` otherwise; a `UNIQUE` constraint on it
   allows at most one live reservation per listing. (A partial unique index would
   be the PostgreSQL-only alternative; H2 used in tests does not support it.)
3. **One transaction.** The listing transition and the order insert commit or roll
   back together; `ListingReservations` requires an existing transaction
   (`Propagation.MANDATORY`).

Cancel/complete lock in the same order (listing → order) so they cannot deadlock
with reservations, and refresh the order after acquiring the lock.

The module depends only on `com.campushub.marketplace.api`, never on marketplace
entities or repositories.
