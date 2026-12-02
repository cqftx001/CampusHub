-- 每个商品同一时刻最多一个 RESERVED 订单（数据库层兜底，防止任何绕过行锁的代码路径造成重复预订）。
-- 做法：active_listing_id 仅在 RESERVED 时等于 listing_id，取消/完成后置 NULL。
-- UNIQUE 约束对 NULL 不生效（PostgreSQL 与 H2 一致），因此历史订单不会占用名额。
-- 选它而不是 PostgreSQL 部分唯一索引 (WHERE status = 'RESERVED')，是因为测试使用的 H2 不支持部分索引。
ALTER TABLE ordering.orders
    ADD COLUMN active_listing_id UUID;

ALTER TABLE ordering.orders
    ADD COLUMN cancelled_by_account_id UUID;

ALTER TABLE ordering.orders
    ADD CONSTRAINT uk_orders_active_listing UNIQUE (active_listing_id);

ALTER TABLE ordering.orders
    ADD CONSTRAINT ck_orders_active_listing
        CHECK (
            (status = 'RESERVED' AND active_listing_id = listing_id)
            OR (status <> 'RESERVED' AND active_listing_id IS NULL)
        );

CREATE INDEX idx_orders_buyer_created ON ordering.orders (buyer_account_id, created_at DESC);
CREATE INDEX idx_orders_seller_created ON ordering.orders (seller_account_id, created_at DESC);
CREATE INDEX idx_orders_listing ON ordering.orders (listing_id);
