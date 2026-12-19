# Wadeh API

A small Node.js/PostgreSQL service for the Wadeh Android app.

## Current scope

- PostgreSQL-backed channel registry.
- Three-digit channel codes with a database uniqueness constraint.
- Public channel discovery.
- Admin-key-protected channel creation, listing, and activation/name updates.
- Health endpoint for Render.

This is the first backend foundation. It does **not** yet provide user identity, live presence, push-to-talk audio, or Agora/ZEGO token issuance. Those must be implemented and tested before describing voice as operational.

## Environment

- `PORT`: supplied by Render.
- `DATABASE_URL`: PostgreSQL connection string.
- `ADMIN_API_KEY`: long random secret, stored only in Render environment variables.
- `DATABASE_SSL=true`: optional, only when required by the database provider.

Never place `ADMIN_API_KEY`, an RTC App Certificate, or an RTC Server Secret in the Android app or public repository.

## API

- `GET /healthz`
- `GET /api/v1/channels` — active public channels only.
- `GET /api/v1/admin/channels` — requires `x-admin-key`.
- `POST /api/v1/admin/channels` — requires `x-admin-key`; body: `{ "code": "245", "name": "الإسعاف", "kind": "humanitarian", "visibility": "public" }`.
- `PATCH /api/v1/admin/channels/:id` — requires `x-admin-key`; supports `name` and `is_active`.

Supported kinds: `general`, `humanitarian`, `private`. Private channels are never returned by public discovery.

## Local checks

```sh
npm install
npm test
DATABASE_URL=postgres://... ADMIN_API_KEY=... npm start
```

## Render

The root `render.yaml` defines a free Node web service for initial testing. Add a PostgreSQL database in the same Render region and set its internal connection string as `DATABASE_URL`. Render's free PostgreSQL databases expire after 30 days; do not store important or irreplaceable production data there.
