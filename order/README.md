# Order Module

Boundary for buying a listing and completing an in-person handoff.

## Current State (data model only)

- `PurchaseOrder` entity, `OrderStatus` (`RESERVED`, `CANCELLED`, `COMPLETED`),
  and `OrderRepository`.
- Flyway `V1_8` creates `ordering.orders` with a listing foreign key, a price
  snapshot, optimistic-lock `version`, and CHECK constraints (positive price,
  buyer ≠ seller, valid status).
- Marketplace `Listing.reserveForOrder` moves an `ACTIVE` listing to `RESERVED`
  and rejects self-reservation.

No HTTP endpoints or services yet.

## Next

Reserve, cancel, and complete endpoints, with concurrency control so a single
listing cannot be reserved by two buyers.
