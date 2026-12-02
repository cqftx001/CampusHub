# Messaging Module

Buyer ↔ seller chat for a listing.

- **Persistence first**: every message is written to PostgreSQL (`messaging` schema) before it is pushed.
- **Real time**: STOMP over WebSocket at `/ws`. Clients authenticate in the CONNECT frame
  (`Authorization: Bearer <access token>`) and subscribe only to their own `/user/queue/messages`.
- **Multi-instance fan-out**: after commit, each message is published to the Redis channel
  `campushub:messaging:chat-events`. Every instance subscribes and delivers to the WebSocket
  sessions it holds locally. Redis Pub/Sub is at-most-once, so clients catch up through
  `GET /api/conversations/{id}/messages?after=<lastSeenMessageId>` after reconnecting.

Set `campushub.messaging.redis-relay.enabled=false` to deliver in-process only (single instance / tests).
