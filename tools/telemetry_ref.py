"""Reference encoder for the FTW Ring T1 telemetry frame (see core/.../Telemetry.kt).
Hubs, the MCP and dashboards can decode the same 24 bytes. Prints the test vector used by
TelemetryCodecTest so Kotlin and Python stay bit-identical."""
import hashlib
import hmac
import struct


def node_id(device_id: str) -> int:
    return int.from_bytes(hashlib.sha256(device_id.encode()).digest()[:4], "big")


def derive_key(transport_secret: bytes) -> bytes:
    return hmac.new(transport_secret, b"ftw-telemetry-v1", hashlib.sha256).digest()


def encode(key, node, seq, uptime, batt, charging, temp, motion, bright, storage, status, interval):
    pct = 0x7F if batt is None else max(0, min(100, batt))
    body = struct.pack("!BBIHHBbHBBBB", 0x54, 1, node, seq & 0xFFFF, min(uptime, 0xFFFF),
                       pct | (0x80 if charging else 0), -128 if temp is None else temp,
                       min(motion, 0xFFFF), bright, 0xFF if storage is None else storage, status, interval)
    return body + hmac.new(key, b"FTW-T1" + body, hashlib.sha256).digest()[:6]


def decode(frame: bytes, key: bytes):
    if len(frame) != 24 or frame[:2] != b"T\x01":
        raise ValueError("not a T1 frame")
    if not hmac.compare_digest(frame[18:], hmac.new(key, b"FTW-T1" + frame[:18], hashlib.sha256).digest()[:6]):
        raise ValueError("bad tag")
    _, _, node, seq, up, b, t, mo, br, st, stat, iv = struct.unpack("!BBIHHBbHBBBB", frame[:18])
    return {"node": f"{node:08x}", "seq": seq, "uptime_min": up,
            "battery": None if b & 0x7F == 0x7F else b & 0x7F, "charging": bool(b & 0x80),
            "temp_c": None if t == -128 else t, "motion": mo, "brightness": br,
            "storage_free": None if st == 0xFF else st, "status": stat, "interval_min": iv}


if __name__ == "__main__":
    key = derive_key(bytes(range(32)))
    f = encode(key, node_id("ring-test-01"), 42, 1440, 87, True, 31, 5, 120, 64, 0b00110101, 5)
    print(f.hex())
    print(decode(f, key))
