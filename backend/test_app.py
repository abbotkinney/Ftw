import base64
import hashlib
import json
import os
import sqlite3
from pathlib import Path

os.environ["FTW_OWNER_TOKEN"] = "test-owner-secret"
os.environ["FTW_DB_PATH"] = "/tmp/ftw-test.sqlite3"
Path(os.environ["FTW_DB_PATH"]).unlink(missing_ok=True)

from fastapi.testclient import TestClient
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

from app import app


def make_identity():
    private = ec.generate_private_key(ec.SECP256R1())
    raw = private.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    public = base64.b64encode(raw).decode()
    device = "test-device-1"
    canonical = f"v=1\ndevice_id={device}\npublic_key={public}".encode()
    proof = base64.b64encode(private.sign(canonical, ec.ECDSA(hashes.SHA256()))).decode()
    request = {"protocol_version": 1, "device_id": device, "public_key": public, "public_key_fingerprint": ":".join(f"{byte:02x}" for byte in hashlib.sha256(raw).digest()), "signature_algorithm": "SHA256withECDSA", "proof": proof}
    return private, request


def test_enroll_activate_metadata_duplicate_and_revoke():
    private, enrollment = make_identity()
    with TestClient(app) as client:
        response = client.post("/v1/enrollment/requests", json=enrollment)
        assert response.status_code == 200
        assert response.json()["state"] == "PENDING"
        activation = client.post("/v1/enrollment/requests".replace("requests", "test-device-1/activate"), headers={"X-FTW-Owner-Token": "test-owner-secret"}, json={"owner_label": "test"})
        assert activation.status_code == 200
        token = activation.json()["access_token"]
        created, expires = 1_700_000_000, 4_102_444_800
        canonical = f"event_id=e1\ndevice_id=test-device-1\ncreated_at={created}\nkind=motion\nduration_ms=5000\nexpires_at={expires}".encode()
        signature = base64.b64encode(private.sign(canonical, ec.ECDSA(hashes.SHA256()))).decode()
        payload = {"event_id":"e1","device_id":"test-device-1","created_at":created,"kind":"motion","duration_ms":5000,"expires_at":expires,"signature":signature,"signature_algorithm":"SHA256withECDSA"}
        headers = {"Authorization": f"Bearer {token}", "X-FTW-Protocol": "metadata-v1"}
        accepted = client.post("/v1/events/metadata", headers=headers, json=payload)
        assert accepted.status_code == 200 and accepted.json()["duplicate"] is False
        duplicate = client.post("/v1/events/metadata", headers=headers, json=payload)
        assert duplicate.status_code == 200 and duplicate.json()["duplicate"] is True
        revoked = client.post("/v1/devices/test-device-1/revoke", headers={"X-FTW-Owner-Token": "test-owner-secret"})
        assert revoked.status_code == 200
        denied = client.post("/v1/events/metadata", headers=headers, json=payload)
        assert denied.status_code == 401
