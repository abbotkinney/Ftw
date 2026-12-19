package com.ftw.connectivity.core

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * FTW Ring telemetry frame T1: an old phone reporting its health as a node.
 *
 * 24 bytes, small enough for one LoRa packet, a BLE advert payload, or an RP-13E body.
 * Plain values (not secret) but authenticated: a 6-byte HMAC-SHA256 tag under a key the
 * parent and child share from the signed join invitation. Readings never include images,
 * audio or location.
 *
 *  0     'T' (0x54)
 *  1     version (1)
 *  2..5  node id: first 4 bytes of SHA-256(deviceId)
 *  6..7  sequence number, u16, wraps
 *  8..9  uptime, minutes, u16, saturates at 65535
 *  10    battery percent 0..100; bit 7 set = charging; 0x7F = unknown
 *  11    battery temperature, whole degrees C, signed; -128 = unknown
 *  12..13 motion events since the last frame, u16, saturates
 *  14    average scene brightness 0..255 (camera luma); 0xFF... is bright, not unknown
 *  15    free storage percent 0..100; 0xFF = unknown
 *  16    status bits: b0 Wi-Fi, b1 Internet, b2 Aware peer, b3 hub, b4 camera on,
 *        b5 recording, b6 low storage, b7 motion detection paused
 *  17    reporting interval, minutes (1..255)
 *  18..23 tag: HMAC-SHA256(key, "FTW-T1" || bytes 0..17), first 6 bytes
 */
data class TelemetryReading(
    val nodeId: Int,
    val seq: Int,
    val uptimeMinutes: Int,
    val batteryPercent: Int?,
    val charging: Boolean,
    val batteryTempC: Int?,
    val motionEvents: Int,
    val brightness: Int,
    val storageFreePercent: Int?,
    val status: Int,
    val intervalMinutes: Int,
) {
    companion object {
        const val WIFI = 1; const val INTERNET = 2; const val AWARE_PEER = 4; const val HUB = 8
        const val CAMERA_ON = 16; const val RECORDING = 32; const val LOW_STORAGE = 64; const val MOTION_PAUSED = 128
    }
}

class TelemetryException(message: String) : IllegalArgumentException(message)

object TelemetryCodec {
    const val SIZE = 24
    private const val BODY = 18
    private const val TAG = 6
    private val DOMAIN = "FTW-T1".toByteArray(Charsets.US_ASCII)

    /** Node id from the device id string, so every node names itself the same way everywhere. */
    fun nodeId(deviceId: String): Int {
        val h = MessageDigest.getInstance("SHA-256").digest(deviceId.toByteArray(Charsets.UTF_8))
        return ((h[0].toInt() and 0xFF) shl 24) or ((h[1].toInt() and 0xFF) shl 16) or
            ((h[2].toInt() and 0xFF) shl 8) or (h[3].toInt() and 0xFF)
    }

    /** Telemetry key from the invitation's 32-byte transport secret, kept separate from the transport key. */
    fun deriveKey(transportSecret: ByteArray): ByteArray {
        require(transportSecret.size >= 32) { "transport secret must be 32 bytes" }
        return hmac(transportSecret, "ftw-telemetry-v1".toByteArray(Charsets.US_ASCII))
    }

    fun encode(r: TelemetryReading, key: ByteArray): ByteArray {
        val b = ByteArray(SIZE)
        b[0] = 0x54; b[1] = 1
        putInt(b, 2, r.nodeId)
        putU16(b, 6, r.seq and 0xFFFF)
        putU16(b, 8, r.uptimeMinutes.coerceIn(0, 0xFFFF))
        val pct = r.batteryPercent?.coerceIn(0, 100) ?: 0x7F
        b[10] = (pct or if (r.charging) 0x80 else 0).toByte()
        b[11] = (r.batteryTempC?.coerceIn(-127, 127) ?: -128).toByte()
        putU16(b, 12, r.motionEvents.coerceIn(0, 0xFFFF))
        b[14] = r.brightness.coerceIn(0, 255).toByte()
        b[15] = (r.storageFreePercent?.coerceIn(0, 100) ?: 0xFF).toByte()
        b[16] = (r.status and 0xFF).toByte()
        b[17] = r.intervalMinutes.coerceIn(1, 255).toByte()
        tag(key, b).copyInto(b, BODY)
        return b
    }

    /** Checks length, magic, version and tag (constant time). Throws on anything wrong. */
    fun decode(frame: ByteArray, key: ByteArray): TelemetryReading {
        if (frame.size != SIZE) throw TelemetryException("telemetry frame must be $SIZE bytes")
        if (frame[0] != 0x54.toByte() || frame[1] != 1.toByte()) throw TelemetryException("not a T1 frame")
        if (!MessageDigest.isEqual(tag(key, frame), frame.copyOfRange(BODY, SIZE))) throw TelemetryException("bad tag")
        val pctRaw = frame[10].toInt() and 0xFF
        val pct = pctRaw and 0x7F
        return TelemetryReading(
            nodeId = getInt(frame, 2),
            seq = getU16(frame, 6),
            uptimeMinutes = getU16(frame, 8),
            batteryPercent = if (pct == 0x7F) null else pct,
            charging = pctRaw and 0x80 != 0,
            batteryTempC = frame[11].toInt().let { if (it == -128) null else it },
            motionEvents = getU16(frame, 12),
            brightness = frame[14].toInt() and 0xFF,
            storageFreePercent = (frame[15].toInt() and 0xFF).let { if (it == 0xFF) null else it },
            status = frame[16].toInt() and 0xFF,
            intervalMinutes = frame[17].toInt() and 0xFF,
        )
    }

    private fun tag(key: ByteArray, frame: ByteArray): ByteArray =
        hmac(key, DOMAIN + frame.copyOfRange(0, BODY)).copyOf(TAG)

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    private fun putInt(b: ByteArray, o: Int, v: Int) { for (i in 0..3) b[o + i] = (v ushr (24 - 8 * i)).toByte() }
    private fun putU16(b: ByteArray, o: Int, v: Int) { b[o] = (v ushr 8).toByte(); b[o + 1] = v.toByte() }
    private fun getInt(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)
    private fun getU16(b: ByteArray, o: Int): Int = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
}

/**
 * Receiver side: accepts each node's frames only in order (16-bit serial arithmetic),
 * so a recorded frame played back later is refused. Window: up to 32767 frames ahead.
 */
class TelemetryReplayGuard {
    private val last = HashMap<Int, Int>()

    @Synchronized fun accept(r: TelemetryReading): Boolean {
        val prev = last[r.nodeId]
        if (prev != null) {
            val ahead = (r.seq - prev) and 0xFFFF
            if (ahead == 0 || ahead >= 0x8000) return false
        }
        last[r.nodeId] = r.seq
        return true
    }

    @Synchronized fun snapshot(): Map<Int, Int> = HashMap(last)
    @Synchronized fun restore(state: Map<Int, Int>) { last.clear(); last.putAll(state) }
}
