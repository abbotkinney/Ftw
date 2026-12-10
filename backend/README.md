# FTW Ring enrollment backend

This is the first backend increment for authorized synchronization. It implements a small SQLite-backed FastAPI service for public-key enrollment, owner-controlled activation/revocation, short-lived bearer tokens, signed metadata verification, and idempotent metadata receipt.

It does **not** accept video, thumbnails, filesystem paths, or credentials in event metadata. It also does not replace production authentication, TLS termination, secret management, database backups, rate limiting, audit logging, or owner account identity. Put it behind a trusted HTTPS reverse proxy and use a high-entropy `FTW_OWNER_TOKEN` outside development.

## Run locally

```bash
cd backend
python3 -m venv .venv
. .venv/bin/activate
pip install -r requirements.txt
export FTW_OWNER_TOKEN="replace-with-a-long-random-secret"
export FTW_DB_PATH="$PWD/ftw.sqlite3"
uvicorn app:app --host 127.0.0.1 --port 8080
```

Submit the public enrollment JSON copied from the Android app:

```bash
curl -X POST http://127.0.0.1:8080/v1/enrollment/requests \
  -H 'content-type: application/json' --data @enrollment.json
```

Owner activation is a separate, privileged action:

```bash
curl -X POST http://127.0.0.1:8080/v1/enrollment/DEVICE_ID/activate \
  -H "X-FTW-Owner-Token: $FTW_OWNER_TOKEN" \
  -H 'content-type: application/json' --data '{"owner_label":"home camera"}'
```

The returned short-lived token must be delivered to the enrolled device through the owner’s secure handoff. In the Android app, open **Authorized sync**, enter the HTTPS endpoint and paste the token, then enable synchronization. The app encrypts the token with Android Keystore-backed AES-GCM in no-backup storage. Do not put it in logs, source control, or a public enrollment request. Because the token is short-lived, re-enter a newly activated token after expiry.

The metadata endpoint requires `Authorization: Bearer <token>` and `X-FTW-Protocol: metadata-v1`. It verifies the device signature and treats repeated event IDs from the same device as idempotent duplicates. The Android worker uploads at most signed metadata for pending events; encrypted video and thumbnails remain local.
