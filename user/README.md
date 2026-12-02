# User Module

Owns user profile data that is separate from credentials (which belong to the
Auth Module).

## Current Scope

- `GET /api/me/profile` returns the current account's profile; fields are
  `null` until the first save.
- `PUT /api/me/profile` replaces avatar URL (HTTPS only), gender, birth date,
  first name, and last name. The profile row is created on first update.
- Concurrent updates are detected (optimistic locking / unique constraint) and
  returned as `409 USER_1001`.
- The `user` schema is owned by this module's Flyway migrations.

See `/api.md` for the HTTP contracts.
