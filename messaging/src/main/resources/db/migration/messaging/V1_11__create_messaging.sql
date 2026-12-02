CREATE SCHEMA IF NOT EXISTS messaging;

-- 一个买家针对一个商品只有一个会话：(listing_id, buyer_account_id) 唯一，
-- 并发“联系卖家”（双击/多标签页）由唯一约束收敛成同一个会话。
CREATE TABLE messaging.conversations
(
    id                   UUID PRIMARY KEY,
    listing_id           UUID                     NOT NULL,
    buyer_account_id     UUID                     NOT NULL,
    seller_account_id    UUID                     NOT NULL,
    listing_title        VARCHAR(160)             NOT NULL,
    last_message_at      TIMESTAMP WITH TIME ZONE,
    last_message_preview VARCHAR(120),
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    version              BIGINT                   NOT NULL DEFAULT 0,

    CONSTRAINT uk_conversations_listing_buyer UNIQUE (listing_id, buyer_account_id),

    CONSTRAINT fk_conversations_listing
        FOREIGN KEY (listing_id) REFERENCES marketplace.listings (id) ON DELETE RESTRICT,

    CONSTRAINT ck_conversations_distinct_participants
        CHECK (buyer_account_id <> seller_account_id)
);

CREATE INDEX idx_conversations_buyer ON messaging.conversations (buyer_account_id, last_message_at DESC);
CREATE INDEX idx_conversations_seller ON messaging.conversations (seller_account_id, last_message_at DESC);

-- 数据库是消息的唯一真相源（source of truth）；Redis Pub/Sub 只负责实时推送。
CREATE TABLE messaging.messages
(
    id                UUID PRIMARY KEY,
    conversation_id   UUID                     NOT NULL,
    sender_account_id UUID                     NOT NULL,
    content           VARCHAR(2000)            NOT NULL,
    -- 客户端生成的幂等键：弱网重发同一条消息不会落两行
    client_message_id VARCHAR(64),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    version           BIGINT                   NOT NULL DEFAULT 0,

    CONSTRAINT fk_messages_conversation
        FOREIGN KEY (conversation_id) REFERENCES messaging.conversations (id) ON DELETE CASCADE,

    CONSTRAINT uk_messages_client_id UNIQUE (conversation_id, sender_account_id, client_message_id)
);

-- 历史分页走 keyset：(conversation_id, created_at, id)
CREATE INDEX idx_messages_conversation_time ON messaging.messages (conversation_id, created_at, id);
