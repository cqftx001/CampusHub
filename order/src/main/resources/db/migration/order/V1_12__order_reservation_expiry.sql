-- 预占超时：买家下单后商品被锁定，如果迟迟不交易，到期自动取消并把商品放回市场。
-- expires_at：预占到期时间（下单时间 + TTL，TTL 可配置，默认 2h）
-- cancel_reason：谁/为什么取消 —— BUYER / SELLER / TIMEOUT
ALTER TABLE ordering.orders
    ADD COLUMN expires_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE ordering.orders
    ADD COLUMN cancel_reason VARCHAR(32);

-- 历史数据回填：老订单按默认 2h 计算到期时间
UPDATE ordering.orders
SET expires_at = created_at + INTERVAL '2' HOUR;

UPDATE ordering.orders
SET cancel_reason = CASE
                        WHEN cancelled_by_account_id = buyer_account_id THEN 'BUYER'
                        ELSE 'SELLER'
    END
WHERE status = 'CANCELLED';

ALTER TABLE ordering.orders
    ALTER COLUMN expires_at SET NOT NULL;

ALTER TABLE ordering.orders
    ADD CONSTRAINT ck_orders_cancel_reason
        CHECK (cancel_reason IS NULL OR cancel_reason IN ('BUYER', 'SELLER', 'TIMEOUT'));

-- 定时任务的查询：WHERE status = 'RESERVED' AND expires_at < now
CREATE INDEX idx_orders_status_expires ON ordering.orders (status, expires_at);
