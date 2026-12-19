# Wadeh API

A small Node.js/PostgreSQL service for the Wadeh Android app.

## Current scope

- PostgreSQL-backed channel registry.
- Database foundation for user identities, channel ownership and memberships, hashed invitation tokens, and revocable sessions.
- Three-digit channel codes with a database uniqueness constraint.
- Public channel discovery.
- Admin-key-protected channel creation, listing, activation/name updates, and channel-code changes.
- Health endpoint for Render.

The identity and membership tables are currently schema foundations only: registration, login, session issuance/validation, invitation redemption, membership APIs, and role enforcement are **not implemented yet**. Live presence, push-to-talk audio, and Agora/ZEGO token issuance are also not implemented. Never treat a database row or an invitation token as authorization until the corresponding authenticated API flow exists and is tested.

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
- `PATCH /api/v1/admin/channels/:id` — requires `x-admin-key`; supports `code`, `name`, and `is_active`. Channel codes must remain three digits; duplicate codes return HTTP 409.

Supported kinds: `general`, `humanitarian`, `private`. Private channels are never returned by public discovery. User records require a normalized E.164 phone number and a password hash; invitation and session tables store SHA-256 token hashes rather than raw bearer tokens. These constraints do not replace the authentication endpoints that are still pending.

## Local checks

```sh
npm install
npm test
DATABASE_URL=postgres://... ADMIN_API_KEY=... npm start
```

## Render

The root `render.yaml` defines a free Node web service and PostgreSQL database for initial testing. Render's free PostgreSQL databases expire after 30 days; do not store important or irreplaceable production data there.
