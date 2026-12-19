package com.ftw.connectivity.core

import org.junit.Assert.*
import org.junit.Test

class TelemetryCodecTest {
    private val key = TelemetryCodec.deriveKey(ByteArray(32) { it.toByte() })
    private val reading = TelemetryReading(
        nodeId = TelemetryCodec.nodeId("ring-test-01"), seq = 42, uptimeMinutes = 1440,
        batteryPercent = 87, charging = true, batteryTempC = 31, motionEvents = 5, brightness = 120,
        storageFreePercent = 64, status = 0b00110101, intervalMinutes = 5,
    )

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun matchesPythonReferenceVector() {
        // tools/telemetry_ref.py prints this exact frame
        assertEquals("540103000921002a05a0d71f000578403505f562f5f46f3f", hex(TelemetryCodec.encode(reading, key)))
    }

    @Test fun roundTrip() {
        assertEquals(reading, TelemetryCodec.decode(TelemetryCodec.encode(reading, key), key))
    }

    @Test fun unknownValuesSurvive() {
        val r = reading.copy(batteryPercent = null, charging = false, batteryTempC = null, storageFreePercent = null)
        assertEquals(r, TelemetryCodec.decode(TelemetryCodec.encode(r, key), key))
    }

    @Test fun refusesTamperWrongKeyAndBadLength() {
        val f = TelemetryCodec.encode(reading, key)
        f[12] = (f[12] + 1).toByte()
        assertThrows(TelemetryException::class.java) { TelemetryCodec.decode(f, key) }
        val g = TelemetryCodec.encode(reading, key)
        assertThrows(TelemetryException::class.java) { TelemetryCodec.decode(g, TelemetryCodec.deriveKey(ByteArray(32))) }
        assertThrows(TelemetryException::class.java) { TelemetryCodec.decode(g.copyOf(23), key) }
    }

    @Test fun replayGuardRefusesOldAndRepeatedFrames() {
        val guard = TelemetryReplayGuard()
        assertTrue(guard.accept(reading))
        assertFalse(guard.accept(reading))                       // same frame again
        assertFalse(guard.accept(reading.copy(seq = 41)))        // older
        assertTrue(guard.accept(reading.copy(seq = 43)))
        val g2 = TelemetryReplayGuard(); g2.restore(mapOf(reading.nodeId to 0xFFFF))
        assertTrue(g2.accept(reading.copy(seq = 0)))             // wraps cleanly
    }
}
