from __future__ import annotations

import base64
import hashlib
import hmac
import os
import secrets
import sqlite3
import time
from contextlib import closing
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.exceptions import InvalidSignature
from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel, Field

DB_PATH = os.getenv("FTW_DB_PATH", str(Path(__file__).with_name("ftw.sqlite3")))
OWNER_TOKEN = os.getenv("FTW_OWNER_TOKEN", "")
TOKEN_TTL_SECONDS = int(os.getenv("FTW_TOKEN_TTL_SECONDS", "900"))

app = FastAPI(title="FTW Ring Enrollment API", version="0.1.0")

class EnrollmentRequest(BaseModel):
    protocol_version: int = Field(ge=1, le=1)
    device_id: str = Field(min_length=1, max_length=128, pattern=r"^[A-Za-z0-9._:-]+$")
    public_key: str
    public_key_fingerprint: str
    signature_algorithm: str
    proof: str

class MetadataRequest(BaseModel):
    event_id: str = Field(min_length=1, max_length=200)
    device_id: str = Field(min_length=1, max_length=128)
    created_at: int
    kind: str = Field(min_length=1, max_length=64)
    duration_ms: int = Field(ge=0, le=86_400_000)
    expires_at: int
    signature: str
    signature_algorithm: str

class ActivateRequest(BaseModel):
    owner_label: str = Field(default="owner", max_length=128)


def db() -> sqlite3.Connection:
    connection = sqlite3.connect(DB_PATH)
    connection.row_factory = sqlite3.Row
    return connection


def init_db() -> None:
    with closing(db()) as connection:
        connection.executescript("""
        CREATE TABLE IF NOT EXISTS devices (
          device_id TEXT PRIMARY KEY,
          public_key_der BLOB NOT NULL,
          fingerprint TEXT NOT NULL,
          state TEXT NOT NULL CHECK(state IN ('PENDING','ACTIVE','REVOKED')),
          owner_label TEXT,
          created_at INTEGER NOT NULL,
          activated_at INTEGER
        );
        CREATE TABLE IF NOT EXISTS tokens (
          token_hash TEXT PRIMARY KEY,
          device_id TEXT NOT NULL REFERENCES devices(device_id),
          expires_at INTEGER NOT NULL,
          revoked INTEGER NOT NULL DEFAULT 0
        );
        CREATE TABLE IF NOT EXISTS metadata_events (
          event_id TEXT PRIMARY KEY,
          device_id TEXT NOT NULL REFERENCES devices(device_id),
          payload TEXT NOT NULL,
          received_at INTEGER NOT NULL
        );
        """)
        connection.commit()


def b64decode(value: str, label: str) -> bytes:
    try:
        return base64.b64decode(value.encode("ascii"), validate=True)
    except Exception as exc:
        raise HTTPException(400, f"invalid_{label}") from exc


def public_key(request: EnrollmentRequest):
    if request.signature_algorithm != "SHA256withECDSA":
        raise HTTPException(400, "unsupported_signature_algorithm")
    raw = b64decode(request.public_key, "public_key")
    try:
        key = serialization.load_der_public_key(raw)
    except Exception as exc:
        raise HTTPException(400, "invalid_public_key") from exc
    if not isinstance(key, ec.EllipticCurvePublicKey) or key.curve.name != "secp256r1":
        raise HTTPException(400, "public_key_must_be_p256")
    fingerprint = ":".join(f"{byte:02x}" for byte in hashlib.sha256(raw).digest())
    if not hmac.compare_digest(fingerprint, request.public_key_fingerprint):
        raise HTTPException(400, "public_key_fingerprint_mismatch")
    canonical = f"v={request.protocol_version}\ndevice_id={request.device_id}\npublic_key={request.public_key}"
    try:
        key.verify(b64decode(request.proof, "proof"), canonical.encode(), ec.ECDSA(hashes.SHA256()))
    except InvalidSignature as exc:
        raise HTTPException(400, "invalid_enrollment_proof") from exc
    return key, raw


def require_owner(token: str | None) -> None:
    if not OWNER_TOKEN or not token or not hmac.compare_digest(token, OWNER_TOKEN):
        raise HTTPException(403, "owner_authorization_required")


def now() -> int:
    return int(time.time())


@app.on_event("startup")
def startup() -> None:
    init_db()


@app.get("/healthz")
def healthz():
    return {"ok": True, "service": "ftw-ring-enrollment"}


@app.post("/v1/enrollment/requests")
def submit_enrollment(request: EnrollmentRequest):
    _, raw = public_key(request)
    timestamp = now()
    with closing(db()) as connection:
        existing = connection.execute("SELECT public_key_der, state FROM devices WHERE device_id=?", (request.device_id,)).fetchone()
        if existing and (existing[0] != raw or existing[1] == "REVOKED"):
            raise HTTPException(409, "device_identity_conflict")
        connection.execute("""INSERT INTO devices(device_id, public_key_der, fingerprint, state, created_at)
            VALUES (?, ?, ?, 'PENDING', ?)
            ON CONFLICT(device_id) DO UPDATE SET fingerprint=excluded.fingerprint""",
            (request.device_id, raw, request.public_key_fingerprint, timestamp))
        connection.commit()
    return {"device_id": request.device_id, "state": "PENDING", "message": "awaiting owner activation"}


@app.post("/v1/enrollment/{device_id}/activate")
def activate(device_id: str, request: ActivateRequest, x_ftw_owner_token: str | None = Header(default=None)):
    require_owner(x_ftw_owner_token)
    issued = secrets.token_urlsafe(32)
    with closing(db()) as connection:
        row = connection.execute("SELECT state FROM devices WHERE device_id=?", (device_id,)).fetchone()
        if not row:
            raise HTTPException(404, "device_not_found")
        if row[0] == "REVOKED":
            raise HTTPException(409, "device_revoked")
        timestamp = now()
        connection.execute("UPDATE devices SET state='ACTIVE', owner_label=?, activated_at=? WHERE device_id=?", (request.owner_label, timestamp, device_id))
        connection.execute("DELETE FROM tokens WHERE device_id=?", (device_id,))
        connection.execute("INSERT INTO tokens(token_hash, device_id, expires_at) VALUES (?, ?, ?)", (hash_token(issued), device_id, timestamp + TOKEN_TTL_SECONDS))
        connection.commit()
    return {"device_id": device_id, "state": "ACTIVE", "access_token": issued, "token_type": "Bearer", "expires_in": TOKEN_TTL_SECONDS}


@app.post("/v1/devices/{device_id}/revoke")
def revoke(device_id: str, x_ftw_owner_token: str | None = Header(default=None)):
    require_owner(x_ftw_owner_token)
    with closing(db()) as connection:
        changed = connection.execute("UPDATE devices SET state='REVOKED' WHERE device_id=?", (device_id,)).rowcount
        connection.execute("UPDATE tokens SET revoked=1 WHERE device_id=?", (device_id,))
        connection.commit()
    if not changed:
        raise HTTPException(404, "device_not_found")
    return {"device_id": device_id, "state": "REVOKED"}


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def authenticate(authorization: str | None, device_id: str) -> sqlite3.Row:
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(401, "bearer_token_required")
    token = authorization[7:].strip()
    with closing(db()) as connection:
        row = connection.execute("""SELECT d.*, t.expires_at, t.revoked, t.token_hash
          FROM tokens t JOIN devices d ON d.device_id=t.device_id
          WHERE t.token_hash=? AND t.device_id=?""", (hash_token(token), device_id)).fetchone()
    if not row or row["state"] != "ACTIVE" or row["revoked"] or row["expires_at"] <= now():
        raise HTTPException(401, "invalid_or_expired_token")
    return row


def verify_metadata(request: MetadataRequest, public_key_der: bytes) -> None:
    if request.signature_algorithm != "SHA256withECDSA":
        raise HTTPException(400, "unsupported_signature_algorithm")
    canonical = f"event_id={request.event_id}\ndevice_id={request.device_id}\ncreated_at={request.created_at}\nkind={request.kind}\nduration_ms={request.duration_ms}\nexpires_at={request.expires_at}"
    try:
        key = serialization.load_der_public_key(public_key_der)
        key.verify(b64decode(request.signature, "signature"), canonical.encode(), ec.ECDSA(hashes.SHA256()))
    except (InvalidSignature, ValueError) as exc:
        raise HTTPException(400, "invalid_metadata_signature") from exc


@app.post("/v1/events/metadata")
def upload_metadata(request: MetadataRequest, authorization: str | None = Header(default=None), x_ftw_protocol: str | None = Header(default=None)):
    if x_ftw_protocol != "metadata-v1":
        raise HTTPException(400, "unsupported_protocol")
    device = authenticate(authorization, request.device_id)
    if request.expires_at <= now():
        raise HTTPException(400, "event_expired")
    verify_metadata(request, device["public_key_der"])
    payload = request.model_dump_json()
    with closing(db()) as connection:
        existing = connection.execute("SELECT device_id FROM metadata_events WHERE event_id=?", (request.event_id,)).fetchone()
        if existing:
            if existing[0] != request.device_id:
                raise HTTPException(409, "event_id_conflict")
            return {"accepted": True, "duplicate": True, "event_id": request.event_id}
        connection.execute("INSERT INTO metadata_events(event_id, device_id, payload, received_at) VALUES (?, ?, ?, ?)", (request.event_id, request.device_id, payload, now()))
        connection.commit()
    return {"accepted": True, "duplicate": False, "event_id": request.event_id}
