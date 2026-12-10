# Enrollment and metadata protocol (Phase 2 foundation)

The Android camera creates a P-256 signing key in the Android Keystore under a non-exportable alias. It also creates a random device ID. The enrollment request contains only the device ID, DER-encoded public key, SHA-256 public-key fingerprint, protocol version, and a proof signature over the canonical request fields. The private key never leaves the phone.

A future backend must authenticate the owner out of band, validate the proof signature, bind the device ID to the owner account, issue a short-lived access token, and expose an explicit activation/revocation state. The camera must not treat copying or sharing an enrollment request as activation.

Metadata upload uses `POST {endpoint}/v1/events/metadata` over HTTPS with platform certificate validation. The request uses `Authorization: Bearer <short-lived-token>`, `Content-Type: application/json`, and `X-FTW-Protocol: metadata-v1`. The JSON body contains `event_id`, `device_id`, `created_at`, `kind`, `duration_ms`, `expires_at`, `signature`, and `signature_algorithm`. The signature covers the newline-delimited canonical fields in `MetadataEnvelopeFactory`; it contains no clip path, thumbnail path, video bytes, credential, or location.

The server must verify the device public key, token subject, event ID, expiry, signature, and idempotency. It should return a stable event identifier and an authenticated durable acknowledgment. Until activation, token provisioning, and a compatible backend exist, the Android worker keeps events local and does not invoke the HTTPS transport.
