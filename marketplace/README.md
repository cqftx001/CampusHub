# Marketplace Module

The Marketplace Module owns the product catalog, fixed-price listings, listing
search, seller-controlled listing lifecycle, listing images, and the listing
detail cache.

## Current Scope

- **Catalog** — a seeded, controlled catalog of two-level categories and
  brands (Flyway `V1_7`). Sellers pick from it and cannot create free-form
  categories or brands.
- **Listings** — fixed USD asking price, condition, delivery method, and 1–8
  ordered image URLs; the first image is the primary image.
- **Search** — optional keyword, category (a first-level slug includes its
  children), brand, condition, and price range, with offset pagination
  (`size` ≤ 50). Only `ACTIVE` listings are searchable.
- **Seller management** — list my listings, replace listing content, and change
  status. Only the seller can edit; edits and status changes carry an
  `expectedVersion` checked by JPA optimistic locking. Repeating the current
  target status is idempotent.
- **Status lifecycle** — sellers move `ACTIVE` ↔ `SOLD` / `WITHDRAWN`.
  `RESERVED` is set and cleared only by the Order Module through
  `com.campushub.marketplace.api` (reserve → `RESERVED`, cancel → `ACTIVE`,
  complete → `SOLD`).
- **Image upload** — multipart upload to Alibaba Cloud OSS. The whole batch is
  validated first (count, size, file signature for JPEG / PNG / WebP); if the
  batch fails part-way, objects already stored are deleted.
- **Listing detail cache** — Redis Cache-Aside for active listing details:
  - entries live 45–60 s (randomized TTL), missing listings 5 s;
  - writes publish `ListingChanged`, and an after-commit listener deletes the
    cache entry;
  - refills claim a unique marker with `SETNX`, and a Lua script writes the
    value only if the marker is still current, so an in-flight read cannot
    write back stale data after an update;
  - Redis failures fall back to the database;
  - `MARKETPLACE_LISTING_CACHE_ENABLED=false` turns the cache off for
    comparison runs.

## Endpoints

| Endpoint | Authorization | Purpose |
|---|---|---|
| `GET /api/marketplace/catalog` | Authenticated | Get categories and brands |
| `POST /api/marketplace/images` | Authenticated | Upload listing images to OSS |
| `GET /api/marketplace/listings` | Authenticated | Search active listings |
| `GET /api/marketplace/listings/{id}` | Authenticated | Get a visible listing |
| `POST /api/marketplace/listings` | Authenticated | Publish an active listing |
| `GET /api/marketplace/listings/mine` | Authenticated seller | Manage owned listings |
| `PUT /api/marketplace/listings/{id}` | Listing seller | Replace listing content |
| `PATCH /api/marketplace/listings/{id}/status` | Listing seller | Sell, withdraw, or reactivate |

Every endpoint returns JSON `401` without a current access token; the frontend
owns login redirects. Request and response contracts are in `/api.md`.

## Module Boundary

Marketplace stores the seller's account UUID but does not depend on the Auth or
User feature modules and has no cross-schema foreign key to them.
`AuthenticatedAccount` from `shared-kernel` is the identity contract.

## Known Limits

- Keyword search uses `LIKE` across several columns, which cannot use a B-tree
  index for leading wildcards; large data sets need full-text search or a
  search engine.
- Offset pagination plus a count query; deep pages get slower.
- Uploaded images that never end up on a listing are not cleaned up yet.

Bidding, offers, carts, payments, and recommendations are out of scope.
Orders and buyer-seller chat live in the Order and Messaging modules.
