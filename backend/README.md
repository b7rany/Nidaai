# Wadeh API

A small Node.js/PostgreSQL service for the Wadeh Android app.

## Current scope

- PostgreSQL-backed channel registry.
- User registration and login using normalized E.164 phone numbers and scrypt password hashes.
- 30-day bearer sessions stored as SHA-256 hashes, with current-user and logout endpoints.
- In-memory IP-based throttling for registration and login attempts.
- Authenticated public-channel joining and membership listing.\n- Private-channel creation with unique server-assigned three-digit codes and owner membership.\n- Owner/moderator-only invitation creation with hashed, expiring, use-limited tokens; atomic invitation redemption.
- Three-digit channel codes with a database uniqueness constraint.
- Public channel discovery.
- Admin-key-protected channel creation, listing, activation/name updates, and channel-code changes.
- Health endpoint for Render.

Account registration, login, session validation, logout, public-channel joining, private-channel creation, membership listing, and private invitation creation/redemption are implemented. Live presence and Android push-to-talk integration are not implemented yet. The authenticated Agora AccessToken2 endpoint is implemented but remains inactive until the Agora credentials are configured in Render. Never treat a database row or an invitation token as authorization until the corresponding authenticated API flow exists and is tested.

## Environment

- `PORT`: supplied by Render.
- `DATABASE_URL`: PostgreSQL connection string.
- `ADMIN_API_KEY`: long random secret, stored only in Render environment variables.
- `AGORA_APP_ID`: Agora project App ID, stored only in Render environment variables.
- `AGORA_APP_CERTIFICATE`: Agora primary App Certificate, stored only in Render environment variables.
- `DATABASE_SSL=true`: optional, only when required by the database provider.

Never place `ADMIN_API_KEY`, an RTC App Certificate, or an RTC Server Secret in the Android app or public repository.

## API

- `GET /healthz`
- `POST /api/v1/rtc/token` — requires a bearer session and active channel membership; body: `{ "channel_code": "101" }`; returns a short-lived Agora RTC token. Requires `AGORA_APP_ID` and `AGORA_APP_CERTIFICATE`.
- `POST /api/v1/auth/register` — body: `{ "phone_e164": "+9677XXXXXXX", "display_name": "اسم المستخدم", "password": "10 أحرف على الأقل" }`; returns a bearer token once.
- `POST /api/v1/auth/login` — body: `{ "phone_e164": "+9677XXXXXXX", "password": "..." }`; returns a bearer token.
- `GET /api/v1/auth/me` — requires `Authorization: Bearer <token>`.
- `POST /api/v1/auth/logout` — revokes the bearer session.
- `GET /api/v1/channels` — active public channels only.\n- `GET /api/v1/me/channels` — requires a bearer session; lists the signed-in user’s active memberships.\n- `POST /api/v1/channels/:code/join` — requires a bearer session; joins an active public channel only.\n- `POST /api/v1/channels/private` — requires a bearer session; body: `{ "name": "اسم القناة" }`; creates a private channel and makes the creator its owner.\n- `POST /api/v1/channels/:id/invitations` — requires owner/moderator membership; body may include `expires_in_hours` (1–168) and `max_uses` (1–1000); returns the raw token once.\n- `POST /api/v1/invitations/redeem` — requires a bearer session; body: `{ "token": "..." }`; redeems a private-channel invitation atomically.
- `GET /api/v1/admin/channels` — requires `x-admin-key`.
- `POST /api/v1/admin/channels` — requires `x-admin-key`; body: `{ "code": "245", "name": "الإسعاف", "kind": "humanitarian", "visibility": "public" }`.
- `PATCH /api/v1/admin/channels/:id` — requires `x-admin-key`; supports `code`, `name`, and `is_active`. Channel codes must remain three digits; duplicate codes return HTTP 409.

Supported kinds: `general`, `humanitarian`, `private`. Private channels are never returned by public discovery. User records require a normalized E.164 phone number and a password hash; invitation and session tables store SHA-256 token hashes rather than raw bearer tokens. Invitation redemption and channel membership authorization remain pending.

## Local checks

```sh
npm install
npm test
DATABASE_URL=postgres://... ADMIN_API_KEY=... npm start
```

## Render

The root `render.yaml` defines a free Node web service and PostgreSQL database for initial testing. Render's free PostgreSQL databases expire after 30 days; do not store important or irreplaceable production data there.
