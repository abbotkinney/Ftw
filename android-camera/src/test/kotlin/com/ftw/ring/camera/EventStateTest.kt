package com.ftw.ring.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventStateTest {
    @Test fun newEventsAreLocalPendingByDefault() {
        val event = CameraEvent(clipPath = "/tmp/clip.ftwclip", thumbnailPath = null, durationMs = 1000)
        assertEquals(EventState.LOCAL_PENDING, event.state)
        assertFalse(event.synced)
    }

    @Test fun stateNamesAreStableProtocolValues() {
        assertEquals("LOCAL_PENDING", EventState.LOCAL_PENDING)
        assertEquals("READY_TO_SYNC", EventState.READY_TO_SYNC)
        assertEquals("SYNCING", EventState.SYNCING)
        assertEquals("SYNCED", EventState.SYNCED)
        assertEquals("CORRUPT", EventState.CORRUPT)
    }

    @Test fun expiredEventsAreDistinguishableFromUnexpiredEvents() {
        val expired = CameraEvent(clipPath = "/tmp/a", thumbnailPath = null, durationMs = 1, expiresAt = 1)
        val active = CameraEvent(clipPath = "/tmp/b", thumbnailPath = null, durationMs = 1, expiresAt = Long.MAX_VALUE)
        assertTrue(expired.expiresAt < System.currentTimeMillis())
        assertFalse(active.expiresAt < System.currentTimeMillis())
    }
}
