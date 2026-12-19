# Wadeh API

Node.js/PostgreSQL backend for the Arabic Android app **واضح**.

## Implemented

- Numbered accounts: user-selected unique IDs from 001–998; reserved administrator IDs 000 and 999.
- Scrypt password and recovery-answer hashes, account recovery, and revocable bearer sessions.
- Root-controlled supervisor delegation with an administrative audit log.
- Public and private channels, invitations, membership roles, and channel member administration.
- Channel conversations with persisted messages and in-app notifications for new messages.
- Activity history for channel joins/leaves, messages, voice connections, and push-to-talk actions.
- Agora RTC token issuance for active channel members.
- Voice-presence heartbeats, stale-presence cleanup, voice-session duration totals, and live participant counts.
- Administrative channel creation and activation/deactivation, with audit records.
- Health endpoint: `GET /healthz`.

## Render configuration

The root `render.yaml` defines the Node service and PostgreSQL database. In the Render Dashboard, open the `wadeh-api` web service and add:

- `AGORA_APP_ID`: App ID from your Agora project.
- `AGORA_APP_CERTIFICATE`: App Certificate from the same Agora project.
- `ROOT_ADMIN_PASSWORD`: initial numeric password for reserved account 000.
- `SUPERVISOR_ADMIN_PASSWORD`: initial numeric password for reserved account 999.

Keep the Agora App Certificate and administrator passwords private. Do not put them in the Android app, GitHub, screenshots, or chat messages.

Other service variables:
- `DATABASE_URL`: supplied by the Render PostgreSQL database.
- `PORT`: supplied by Render.
- `NODE_VERSION`: set to 22 in `render.yaml`.
- `SECURITY_QUESTIONS_JSON`: optional override for the six built-in recovery questions.

The default Android API URL is `https://wadeh-api.onrender.com`. If the service has a different Render hostname, build Android with `-PWADEH_API_BASE_URL=https://YOUR-SERVICE.onrender.com`.

Administrator accounts are created only if their reserved IDs do not already exist. Restarting the service does not reset an existing administrator password. Enter the initial passwords in Render Environment settings, not in source code.

## API

### Authentication and accounts
- `POST /api/v2/auth/register`
- `POST /api/v2/auth/login`
- `GET /api/v1/auth/me`
- `POST /api/v1/auth/logout`
- `GET /api/v2/auth/questions`
- `GET /api/v2/auth/recovery-question?public_id=001`
- `POST /api/v2/auth/recover`
- `POST /api/v2/auth/password`
- `POST /api/v2/auth/recovery-setup`

### Channels, members, and conversations
- `GET /api/v1/channels`
- `GET /api/v1/me/channels`
- `POST /api/v1/channels/:code/join`
- `POST /api/v1/channels/:code/leave`
- `POST /api/v1/channels/private`
- `GET /api/v1/channels/:code/members`
- `PATCH /api/v1/channels/:code/members/:publicId`
- `DELETE /api/v1/channels/:code/members/:publicId`
- `POST /api/v1/channels/:code/invitations`
- `POST /api/v1/invitations/redeem`
- `GET /api/v1/channels/:code/messages`
- `POST /api/v1/channels/:code/messages`

### Activity, notifications, and voice
- `GET /api/v1/activity`
- `GET /api/v1/notifications`
- `PATCH /api/v1/notifications/:id/read`
- `POST /api/v1/voice/presence`
- `GET /api/v1/stats`
- `POST /api/v1/rtc/token`

### Administration
- `GET /api/v1/admin/channels`
- `POST /api/v1/admin/channels`
- `PATCH /api/v1/admin/channels/:id`
- `GET /api/v2/admin/users`
- `PATCH /api/v2/admin/users/:publicId`
- `GET /api/v2/admin/delegation`
- `POST /api/v2/admin/delegation`
- `GET /api/v2/admin/audit`

All administrative routes require an authenticated administrator session. The root administrator 000 alone can grant or revoke supervisor 999 delegation. Supervisor access is effective only while delegation is enabled.

## Push-to-talk flow

1. Sign in or create an account. New accounts choose a unique three-digit ID.
2. Join a public channel or use an invitation for a private channel.
3. Press the call button. The app requests microphone permission if needed, obtains an RTC token, and joins the Agora channel with its microphone muted.
4. After connection, the app reports voice presence to the backend and sends periodic heartbeats. Press the call button again to transmit; press again to mute while continuing to listen.
5. Leaving the voice connection closes the recorded session. Stale presence is cleaned up when statistics are requested.
6. Messages, channel joins/leaves, voice sessions, and push-to-talk actions appear in the user's activity history. New channel messages and membership changes create in-app notifications.

## Verification still required

CI validates the backend syntax, PostgreSQL migrations/tests, and Android debug build. It does not prove that the hosted service is deployed or that live audio works.

Before treating voice as ready:
1. Configure Agora credentials and administrator passwords in Render Environment settings.
2. Deploy the latest backend branch after reviewing and merging the pull request.
3. Verify the actual Render hostname and `/healthz`.
4. Test account creation, login, recovery, administrator delegation, channel management, notifications, and voice presence on the deployed service.
5. Test two separate Android devices signed into different accounts in the same channel.

In-app notifications are implemented. System push notifications (FCM), reliable background audio while the app is minimized/locked, and production monitoring still require separate setup and real-device validation. Do not treat the app as production-ready until those steps are completed.

## Local checks

```sh
npm install
npm test
DATABASE_URL=postgres://... npm start
```

The free Render PostgreSQL plan is intended for initial testing; check its current expiry and persistence limits before storing important data.
