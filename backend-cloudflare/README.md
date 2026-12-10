# FTW Ring Cloudflare D1 backend

This is the Cloudflare-native enrollment and metadata backend for FTW Ring. It preserves the Android API paths and stores metadata only. No video, thumbnail, filesystem path, or private key is accepted.

## API surface

- `GET /healthz`
- `POST /v1/enrollment/requests`
- `POST /v1/enrollment/{device_id}/activate` — owner-token protected; activates a pending device and issues a short-lived token.
- `POST /v1/devices/{device_id}/token/rotate` — owner-token protected; replaces the current token without changing the device identity or public key.
- `POST /v1/devices/{device_id}/revoke` — owner-token protected; revokes the device and all current tokens.
- `POST /v1/devices/{device_id}/reactivate` — owner-token protected; reactivates a deliberately revoked device with the same enrolled identity and issues a new token.
- `GET /v1/devices/{device_id}/status` — owner-token protected; returns device state, token expiry, metadata count, and last metadata receipt time.
- `GET /v1/devices/{device_id}/status` — also accepts the device’s short-lived bearer token for the viewer.
- `GET /v1/devices/{device_id}/events?offset=0&limit=20` — bearer-token protected paginated metadata and media catalog list.
- `GET /v1/devices/{device_id}/events/{event_id}` — bearer-token protected event detail and media catalog.
- `POST /v1/events/metadata` — bearer-token protected; verifies the signed Android envelope and returns `acknowledged_at`.
- `PUT /v1/devices/{device_id}/events/{event_id}/media/video` — bearer-token protected; accepts only the phone’s encrypted clip envelope.
- `PUT /v1/devices/{device_id}/events/{event_id}/media/thumbnail` — bearer-token protected; accepts only the phone’s encrypted thumbnail envelope.
- `GET /v1/devices/{device_id}/events/{event_id}/media/{video|thumbnail}` — bearer-token protected download before expiry.
- `POST /v1/media/prune` — owner-token protected manual expiry pass; the Worker also runs this hourly through its Cron Trigger.

The Worker issues 15-minute bearer tokens. Rotation and reactivation invalidate any previous token. Device identity is not replaced by rotation or reactivation; a revoked device can only be restored by the owner-token-protected reactivation route.

## Deploy from a browser-accessible terminal

Wrangler can be run from a cloud shell, GitHub Codespaces, or another machine; it does not need to run on the Android phone itself.

```bash
cd backend-cloudflare
npm install
npx wrangler login
npx wrangler d1 create ftw-ring-events
```

Copy the returned database ID into `wrangler.jsonc`, then apply the migration and configure the owner secret:

```bash
npx wrangler d1 migrations apply ftw-ring-events --remote
npx wrangler r2 bucket create ftw-ring-media
printf '%s' "$(python3 -c 'import secrets; print(secrets.token_urlsafe(32))')" | npx wrangler secret put FTW_OWNER_TOKEN
npx wrangler deploy
```

The D1 command applies all migrations, including the `media_objects` catalog added for encrypted media retention. The R2 bucket name must match the `bucket_name` in `wrangler.jsonc`.

Cloudflare provides an HTTPS Worker URL such as `https://ftw-ring-enrollment.<account>.workers.dev`. Put that base URL in the Android app’s **Authorized synchronization** screen. Media upload remains disabled until enabled in the Android retention policy.

### Enabling encrypted media uploads

The Android **Retention and media policy** screen keeps media upload disabled by default. If enabled, the app uploads the existing AES-GCM `.ftwclip` envelopes only after the corresponding metadata event has been acknowledged. The Worker stores those opaque encrypted bytes in the private `ftw-ring-media` R2 bucket; it does not receive plaintext video or thumbnails.

The screen separately controls **server media retention days** from 1–30 days. The hourly Worker schedule removes expired R2 objects and their D1 catalog rows. Server expiry never deletes a file still stored locally.

The **Delete local encrypted media only after all enabled media uploads succeed** option is off by default. If enabled, the app deletes local video and thumbnail files only after both R2 upload acknowledgments succeed and retains the event metadata row marked as locally deleted. If an upload fails, local files remain.

To save a server copy before expiry, download it while the token is valid:

```bash
curl -L "$WORKER_URL/v1/devices/$DEVICE_ID/events/$EVENT_ID/media/video" \
  -H "Authorization: Bearer $ACCESS_TOKEN" --output "$EVENT_ID.ftwclip"
curl -L "$WORKER_URL/v1/devices/$DEVICE_ID/events/$EVENT_ID/media/thumbnail" \
  -H "Authorization: Bearer $ACCESS_TOKEN" --output "$EVENT_ID.thumb.ftwclip"
```

These downloaded files remain encrypted FTW envelopes. They are not ordinary playable MP4/JPEG files unless opened through an authorized FTW Ring device with the corresponding local key.

## Owner lifecycle commands

Use the same `FTW_OWNER_TOKEN` secret value in the `X-FTW-Owner-Token` header. Keep this value private and do not paste it into the Android bearer-token field.

Rotate a token for an active device without changing its enrolled identity:

```bash
curl -X POST "$WORKER_URL/v1/devices/$DEVICE_ID/token/rotate" \
  -H "X-FTW-Owner-Token: $FTW_OWNER_TOKEN"
```

Revoke a device immediately:

```bash
curl -X POST "$WORKER_URL/v1/devices/$DEVICE_ID/revoke" \
  -H "X-FTW-Owner-Token: $FTW_OWNER_TOKEN"
```

Reactivate a device that the owner previously revoked, keeping the same public-key identity:

```bash
curl -X POST "$WORKER_URL/v1/devices/$DEVICE_ID/reactivate" \
  -H "X-FTW-Owner-Token: $FTW_OWNER_TOKEN"
```

Inspect lifecycle state and the most recent metadata receipt:

```bash
curl "$WORKER_URL/v1/devices/$DEVICE_ID/status" \
  -H "X-FTW-Owner-Token: $FTW_OWNER_TOKEN"
```

Paste the returned `access_token` into the Android **Authorized synchronization** screen. After rotation or reactivation, the old token must stop working. The Android UI reports local token expiry, last sync attempt, queue depth, acknowledgment count, last server acknowledgment, and the most recent authentication or transport error.

## Verify idempotency and D1 rows

A successful metadata response contains `accepted: true`, the event ID, and `acknowledged_at`. Replaying the exact same signed metadata event returns `duplicate: true` and the original acknowledgment timestamp. It does not create another `metadata_events` row.

From the backend directory, query the remote D1 database:

```bash
npx wrangler d1 execute ftw-ring-events --remote \
  --command "SELECT event_id, device_id, received_at FROM metadata_events ORDER BY received_at DESC LIMIT 20;"

npx wrangler d1 execute ftw-ring-events --remote \
  --command "SELECT device_id, state, activated_at FROM devices ORDER BY created_at DESC;"
```

## D1 backup and restore procedure

Export a full remote schema-and-data SQL snapshot before schema changes or on a regular owner-controlled schedule. The export can contain sensitive device metadata, so store it outside the repository with restricted permissions:

```bash
mkdir -p backups
chmod 700 backups
npx wrangler d1 export ftw-ring-events --remote \
  --output="backups/ftw-ring-$(date -u +%Y%m%dT%H%M%SZ).sql"
chmod 600 backups/*.sql
```

You can export only schema, only data, or a single table when needed:

```bash
npx wrangler d1 export ftw-ring-events --remote --output=backups/schema.sql --no-data
npx wrangler d1 export ftw-ring-events --remote --output=backups/data.sql --no-schema
npx wrangler d1 export ftw-ring-events --remote --table=metadata_events --output=backups/metadata.sql
```

To restore into a separate test database, create or select a destination database and execute the SQL export. Verify the tables and row counts before considering a production restore:

```bash
npx wrangler d1 execute ftw-ring-events-restore --remote --file=backups/ftw-ring-YYYYMMDDTHHMMSSZ.sql
npx wrangler d1 execute ftw-ring-events-restore --remote \
  --command "SELECT name FROM sqlite_schema WHERE type='table' ORDER BY name;"
```

Do not test a restore directly over the production database. Keep the Worker’s `FTW_OWNER_TOKEN` secret backed up separately in a password manager or secret manager; it is not included in a D1 export. Cloudflare’s current D1 documentation notes that a running export blocks other database requests, so perform exports during a quiet period.

## Local development

```bash
cp .dev.vars.example .dev.vars
npm run db:local
npm run dev
```

`.dev.vars` is ignored and must never be committed. Use a long random `FTW_OWNER_TOKEN`; the Worker rejects owner actions when the secret is absent.

## Security boundaries and remaining hardening

Owner activation, rotation, revocation, status, and reactivation are still protected by one administrative bearer secret. Before production use, replace or front this with Cloudflare Access or an authenticated owner application, add rate limits and audit logs, monitor deployment and backup jobs, and review enrollment handoff. Free Workers/D1 quotas and Cloudflare account recovery remain operational dependencies. Metadata synchronization does not authorize video upload or local deletion.
