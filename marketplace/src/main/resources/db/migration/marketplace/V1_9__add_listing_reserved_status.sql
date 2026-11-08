ALTER TABLE marketplace.listings
    DROP CONSTRAINT ck_marketplace_listings_status;

ALTER TABLE marketplace.listings
    ADD CONSTRAINT ck_marketplace_listings_status
        CHECK (status IN ('ACTIVE', 'RESERVED', 'SOLD', 'WITHDRAWN'));