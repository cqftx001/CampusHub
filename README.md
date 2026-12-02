# CampusHub

![Java](https://img.shields.io/badge/Java-21-ED8B00?style=flat&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.3-6DB33F?style=flat&logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?style=flat&logo=postgresql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-7-FF4438?style=flat&logo=redis&logoColor=white)
[![CI](https://github.com/cqftx001/CampusHub/actions/workflows/ci.yml/badge.svg)](https://github.com/cqftx001/CampusHub/actions/workflows/ci.yml)

CampusHub 是一个校园二手交易项目。后端使用 Java 21、Spring Boot、PostgreSQL 和 Redis，采用 Maven 多模块单体架构。现有链路覆盖邮箱注册与登录、商品发布与检索、卖家编辑与上下架，以及阿里云 OSS 图片上传。React 前端位于 [CampusHub-Web](https://github.com/cqftx001/CampusHub-Web)。

CampusHub is a **modular-monolith backend for a campus marketplace**, built
with Java and Spring Boot.

The project focuses on production-oriented backend concerns such as
authentication, session security, transactional boundaries, database
migrations, module isolation, and testable service design.

## Demo

![CampusHub Demo](./demo.gif)

---

## Engineering Highlights

- **Secure authentication** — BCrypt credentials, JWT access tokens, email
  verification, login rate limiting, and password recovery.
- **Session lifecycle** — persisted login sessions, single-use rotating refresh
  tokens, token hashing, and session revocation.
- **Redis-backed security state** — active JWT tracking, verification tokens,
  cooldowns, and login rate limiting.
- **Modular architecture** — Maven multi-module design with `campushub-app`
  acting as the composition root and feature modules kept isolated by default.
- **Database ownership** — PostgreSQL schemas and versioned Flyway migrations
  owned by individual feature modules.
- **Marketplace** — filtered and paginated search, seller ownership checks,
  optimistic locking for listing edits and status changes, and OSS image
  validation with cleanup after partial upload failures.
- **Oversell-proof ordering** — reservation locks the listing row
  (`SELECT … FOR NO KEY UPDATE`) so concurrent buyers queue instead of racing; a
  unique `active_listing_id` column guarantees at most one live reservation per
  listing even if a code path skips the lock. A 20-thread test proves exactly
  one winner, on H2 and PostgreSQL 16.
- **Reservation timeout with RabbitMQ** — a reservation that is not picked up
  within 2 hours is cancelled and the listing goes back on sale. The order id
  goes to a delay queue (queue TTL + dead-letter exchange, no plugin); the
  consumer re-checks the order under the listing row lock, so duplicate
  messages and races with "complete" are harmless. A 5-minute scan catches
  lost messages.
- **Real-time buyer–seller chat** — STOMP over WebSocket, authenticated in the
  CONNECT frame with the same JWT + Redis session check as REST. Messages are
  persisted first, pushed after commit, and fanned out across instances with
  Redis Pub/Sub; clients catch up with cursor pagination after reconnecting.
- **Redis business cache** — active listing details use Cache-Aside with
  after-commit invalidation and guarded refills.
- **Automated verification** — JUnit 5 tests and GitHub Actions CI.

---

## Architecture

```text
                    campushub-app
                         │
        ┌────────────────┼────────────────┐
        │                │                │
       auth             user         marketplace
        │                │                │
        └────────────────┼────────────────┘
                         │
                   shared-kernel

     order (→ marketplace.api)   messaging (→ marketplace.api)

     assistant (→ ListingService, OrderService；Spring AI 工具调用，见 assistant/README.md)

        Future module boundaries:
        payment
```

## 验证现有功能

后端使用 JDK 21，在仓库根目录执行 `mvn -B verify`。现有集成测试使用 H2 的 PostgreSQL 兼容模式，部分 Redis 和 OSS 交互使用测试替身。HTTP 接口见 [API 文档](api.md)。

在 Web 仓库执行 `npm ci`、`npm run build` 和 `npm run lint`。开发环境中 Vite 在 `localhost:3000` 将 `/api` 转发到 `localhost:8080`。后端仓库的 Docker Compose 提供 PostgreSQL、Redis、RabbitMQ 和 Mailpit。

## 商品缓存

Redis 缓存可售商品详情，命中记录保留 45–60 秒，查不到的商品保留 5 秒。商品写入成功提交后触发 `ListingChanged` 监听器并删除缓存。回填通过 Lua 比较唯一标记，失效后在途请求无法写回旧值。缓存读写失败时，详情回源或等待 TTL 收敛。用 `MARKETPLACE_LISTING_CACHE_ENABLED=false` 可关闭业务缓存做对照。

## 开发路线

1. ~~订单模块：预订、取消、线下成交，并发防超卖~~（已完成）；~~买卖双方实时聊天~~（已完成）。
2. 用固定数据集和负载做缓存开关对照，记录延迟、吞吐和数据库查询量。
3. 提供应用容器、演示数据和健康检查。引入 MQ 时，将订单状态事件和商品失效事件写入同事务 Outbox，由消费者幂等处理。
