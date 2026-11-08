CREATE SCHEMA IF NOT EXISTS ordering;

CREATE TABLE ordering.orders
(
    id                UUID PRIMARY KEY,
    listing_id        UUID                     NOT NULL,
    buyer_account_id  UUID                     NOT NULL,
    seller_account_id UUID                     NOT NULL,
    listing_title     VARCHAR(160)             NOT NULL,
    price             NUMERIC(12, 2)           NOT NULL,
    currency          VARCHAR(3)               NOT NULL,
    status            VARCHAR(32)              NOT NULL,
    pickup_note       VARCHAR(500),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    version           BIGINT                   NOT NULL DEFAULT 0,

    CONSTRAINT fk_orders_listing
        FOREIGN KEY (listing_id)
            REFERENCES marketplace.listings (id)
            ON DELETE RESTRICT,

    CONSTRAINT ck_orders_distinct_participants
        CHECK (buyer_account_id <> seller_account_id),

    CONSTRAINT ck_orders_price
        CHECK (price > 0),

    CONSTRAINT ck_orders_status
        CHECK (status IN ('RESERVED', 'CANCELLED', 'COMPLETED'))
);