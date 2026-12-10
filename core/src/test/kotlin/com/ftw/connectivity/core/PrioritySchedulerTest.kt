package com.ftw.connectivity.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PrioritySchedulerTest {
    @get:Rule val temp = TemporaryFolder()
    private val clock = TestClock()
    private val crypto = PacketCrypto(TestKeys(), clock)
    private fun store() = FilePacketStore(temp.newFolder().toPath(), clock = clock)
    private class Transport(var response: (QueuedPacket, Int) -> SendResult = { p, n ->
        val end = minOf(p.encryptedPayload.size.toLong(), p.offset + n)
        SendResult.Accepted(end, end == p.encryptedPayload.size.toLong())
    }) : PacketTransport {
        val sent = mutableListOf<QueuedPacket>()
        override fun send(packet: QueuedPacket, maxChunkBytes: Int): SendResult {
            sent += packet.detached(); return response(packet, maxChunkBytes)
        }
    }
    private fun scheduler(store: PacketStore, transport: PacketTransport, policy: SchedulerPolicy = SchedulerPolicy()) =
        PriorityScheduler(store, transport, clock, policy, deterministicJitter)

    @Test fun everyAuthorizationValidationReachabilityAndPortalGateIsStrict() {
        store().use { store ->
            val transport = Transport(); val scheduler = scheduler(store, transport)
            assertTrue(scheduler.enqueue(packet(crypto, clock)))
            for (state in listOf(ConnectivitySnapshot(), online.copy(authorized = false), online.copy(internetValidated = false),
                online.copy(endpointReachable = false), online.copy(captivePortal = true))) assertFalse(scheduler.tick(state))
            assertTrue(transport.sent.isEmpty()); assertTrue(scheduler.tick(online)); assertTrue(store.wasDelivered("id"))
        }
    }
    @Test fun exactPacketKindPriorityAndThumbnailFirst() {
        store().use { store ->
            val transport = Transport(); val scheduler = scheduler(store, transport)
            for (kind in PacketKind.entries.reversed()) assertTrue(scheduler.enqueue(packet(crypto, clock, kind.name, kind,
                dependency = if (kind == PacketKind.VIDEO) "THUMBNAIL" else null)))
            repeat(6) { assertTrue(scheduler.tick(online)) }
            assertEquals(PacketKind.entries.toList(), transport.sent.map { it.kind })
            assertFalse(scheduler.tick(online))
        }
    }
    @Test fun videoDefersOnWeakAndMeteredLinksWhileEmergencyCanProceed() {
        store().use { store ->
            val transport = Transport(); val scheduler = scheduler(store, transport)
            assertTrue(scheduler.enqueue(packet(crypto, clock, "thumb", PacketKind.THUMBNAIL)))
            assertTrue(scheduler.enqueue(packet(crypto, clock, "video", PacketKind.VIDEO, dependency = "thumb")))
            assertTrue(scheduler.tick(online)); assertEquals("thumb", transport.sent.single().id)
            assertFalse(scheduler.tick(online.copy(reliable = false)))
            assertFalse(scheduler.tick(online.copy(metered = true)))
            assertTrue(scheduler.enqueue(packet(crypto, clock, "emergency")))
            assertTrue(scheduler.tick(online.copy(metered = true, reliable = false)))
            assertEquals("emergency", transport.sent.last().id)
            assertTrue(scheduler.tick(online)); assertEquals("video", transport.sent.last().id)
        }
    }
    @Test fun videoCannotRunBeforeItsThumbnailIsDelivered() {
        store().use { store ->
            val transport = Transport(); val scheduler = scheduler(store, transport)
            assertTrue(scheduler.enqueue(packet(crypto, clock, "video", PacketKind.VIDEO, dependency = "missing")))
            assertFalse(scheduler.tick(online)); assertTrue(transport.sent.isEmpty())
            assertFalse(scheduler.enqueue(packet(crypto, clock, "invalid", PacketKind.VIDEO, dependency = "missing").copy(thumbnailDependencyId = null)))
        }
    }
    @Test fun lateThumbnailMustMatchItsAlreadyQueuedDependentVideo() {
        store().use { store ->
            val scheduler = scheduler(store, Transport())
            scheduler.enqueue(packet(crypto, clock, "video", PacketKind.VIDEO, dependency = "thumb"))
            assertFalse(scheduler.enqueue(packet(crypto, clock, "thumb", PacketKind.HEALTH)))
            val thumb = packet(crypto, clock, "thumb", PacketKind.THUMBNAIL)
            assertFalse(scheduler.enqueue(thumb.copy(eventId = "different")))
            assertFalse(scheduler.enqueue(thumb.copy(destination = "different")))
            assertTrue(scheduler.enqueue(thumb)); assertTrue(scheduler.tick(online)); assertTrue(scheduler.tick(online))
        }
    }
    @Test fun aSingleChunkEnablesEmergencyPreemption() {
        store().use { store ->
            store.markDelivered("thumb", clock.time + 60_000)
            val transport = Transport(); val scheduler = scheduler(store, transport, SchedulerPolicy(chunkBytes = 10))
            assertTrue(scheduler.enqueue(packet(crypto, clock, "video", PacketKind.VIDEO, payloadBytes = 100, dependency = "thumb")))
            assertTrue(scheduler.tick(online)); assertEquals(1, transport.sent.size)
            assertEquals(10L, store.all().single().offset)
            assertTrue(scheduler.enqueue(packet(crypto, clock, "urgent")))
            assertTrue(scheduler.tick(online)); assertEquals("urgent", transport.sent.last().id)
            assertEquals(2, transport.sent.size)
        }
    }
    @Test fun handoffRetryAndProcessRestartPreserveCiphertextOffset() {
        val dir = temp.newFolder().toPath(); val transport = Transport()
        FilePacketStore(dir, clock = clock).use { store ->
            val scheduler = scheduler(store, transport, SchedulerPolicy(chunkBytes = 10))
            scheduler.enqueue(packet(crypto, clock))
            assertTrue(scheduler.tick(online))
            transport.response = { _, _ -> SendResult.Retry(2_000) }
            assertTrue(scheduler.tick(online.copy(networkId = "handoff")))
            assertEquals(10L, store.all().single().offset); assertEquals(1, store.all().single().attempts)
        }
        FilePacketStore(dir, clock = clock).use { store ->
            val resumedTransport = Transport(); val scheduler = scheduler(store, resumedTransport, SchedulerPolicy(chunkBytes = 10))
            assertFalse(scheduler.tick(online)); clock.advance(2_000)
            assertTrue(scheduler.tick(online.copy(networkId = "network-b")))
            assertEquals(10L, resumedTransport.sent.single().offset)
            assertEquals(20L, store.all().single().offset); assertEquals(0, store.all().single().attempts)
        }
    }
    @Test fun authenticatedDurableServerRewindResumesFromEarlierOffset() {
        store().use { store ->
            val transport = Transport(); val scheduler = scheduler(store, transport, SchedulerPolicy(chunkBytes = 10))
            scheduler.enqueue(packet(crypto, clock)); scheduler.tick(online); scheduler.tick(online)
            assertEquals(20L, store.all().single().offset)
            transport.response = { _, _ -> SendResult.Accepted(5, false) }
            assertTrue(scheduler.tick(online)); assertEquals(5L, store.all().single().offset)
            assertFalse(store.wasDelivered("id"))
            transport.response = { p, n -> SendResult.Accepted(p.offset + n, false) }
            assertTrue(scheduler.tick(online)); assertEquals(5L, transport.sent.last().offset)
            assertEquals(15L, store.all().single().offset)
        }
    }
    @Test fun malformedAckCannotAdvanceOrMarkDelivered() {
        for (ack in listOf(SendResult.Accepted(0, false), SendResult.Accepted(11, false),
            SendResult.Accepted(1, true), SendResult.Accepted(Long.MAX_VALUE, true))) {
            store().use { store ->
                val transport = Transport { _, _ -> ack }; val scheduler = scheduler(store, transport, SchedulerPolicy(chunkBytes = 10))
                scheduler.enqueue(packet(crypto, clock)); assertTrue(scheduler.tick(online))
                assertEquals(0L, store.all().single().offset); assertEquals(1, store.all().single().attempts)
                assertFalse(store.wasDelivered("id"))
            }
        }
    }
    @Test fun endOffsetRequiresExplicitCompleteAck() {
        store().use { store ->
            val p = packet(crypto, clock); val transport = Transport { _, _ -> SendResult.Accepted(p.encryptedPayload.size.toLong(), false) }
            val scheduler = scheduler(store, transport); scheduler.enqueue(p); scheduler.tick(online)
            assertFalse(store.wasDelivered(p.id)); assertEquals(0L, store.all().single().offset)
        }
    }
    @Test fun failureBudgetAndExponentialBackoffAreBoundedAndNotDelivery() {
        store().use { store ->
            val transport = Transport { _, _ -> SendResult.Retry() }
            val scheduler = scheduler(store, transport, SchedulerPolicy(maxConsecutiveFailures = 3, baseRetryMillis = 1_000, maxRetryMillis = 2_000))
            scheduler.enqueue(packet(crypto, clock)); scheduler.tick(online)
            assertEquals(clock.time + 500, store.all().single().nextAttemptAtMillis)
            assertFalse(scheduler.tick(online)); clock.advance(500); scheduler.tick(online)
            assertEquals(clock.time + 1_000, store.all().single().nextAttemptAtMillis)
            clock.advance(1_000); scheduler.tick(online)
            assertEquals(3, store.all().single().attempts); assertFalse(store.wasDelivered("id"))
            assertEquals(3, transport.sent.size)
            repeat(10) { clock.advance(1_000); assertTrue(scheduler.tick(online)) }
            assertEquals(3, store.all().single().attempts)
            assertEquals("id", store.all().single().id)
            transport.response = { p, _ -> SendResult.Accepted(p.encryptedPayload.size.toLong(), true) }
            clock.advance(1_000); assertTrue(scheduler.tick(online))
            assertTrue(store.wasDelivered("id")); assertTrue(store.all().isEmpty())
        }
    }
    @Test fun oversizedServerRetryIsClampedAndExpiryCleansEvenOffline() {
        store().use { store ->
            val transport = Transport { _, _ -> SendResult.Retry(Long.MAX_VALUE) }
            val scheduler = scheduler(store, transport, SchedulerPolicy(maxRetryMillis = 2_000))
            scheduler.enqueue(packet(crypto, clock)); scheduler.tick(online)
            assertEquals(clock.time + 2_000, store.all().single().nextAttemptAtMillis)
            clock.advance(60_000); assertFalse(scheduler.tick(ConnectivitySnapshot()))
            assertTrue(store.all().isEmpty()); assertFalse(store.wasDelivered("id"))
            val expired = QueuedPacket("expired", PacketKind.EMERGENCY, "event", "dest", 0, 10, byteArrayOf(1))
            assertFalse(scheduler.enqueue(expired))
        }
    }
    @Test fun rejectedThumbnailDoesNotPoisonDependencyAsDelivered() {
        store().use { store ->
            val transport = Transport { _, _ -> SendResult.Rejected("permanent") }; val scheduler = scheduler(store, transport)
            scheduler.enqueue(packet(crypto, clock, "thumb", PacketKind.THUMBNAIL))
            scheduler.enqueue(packet(crypto, clock, "video", PacketKind.VIDEO, dependency = "thumb"))
            assertTrue(scheduler.tick(online)); assertFalse(store.wasDelivered("thumb")); assertFalse(scheduler.tick(online))
        }
    }
    @Test fun dedupAndCapacityNeverSilentlyEvictEmergency() {
        store().use { store ->
            val transport = Transport(); val scheduler = scheduler(store, transport, SchedulerPolicy(maxQueuedPackets = 1))
            val p = packet(crypto, clock); assertTrue(scheduler.enqueue(p)); assertFalse(scheduler.enqueue(p))
            assertFalse(scheduler.enqueue(packet(crypto, clock, "new"))); assertEquals("id", store.all().single().id)
            scheduler.tick(online); assertFalse(scheduler.enqueue(p))
        }
    }
    @Test fun transportExceptionIsRetriedAndExpiryDuringSendIsNotDelivery() {
        store().use { store ->
            val transport = Transport { _, _ -> throw IllegalStateException("lost network") }; val scheduler = scheduler(store, transport)
            scheduler.enqueue(packet(crypto, clock)); assertTrue(scheduler.tick(online)); assertEquals(1, store.all().single().attempts)
            clock.advance(500)
            transport.response = { p, _ -> clock.time = p.expiresAtMillis; SendResult.Accepted(p.encryptedPayload.size.toLong(), true) }
            scheduler.tick(online); assertTrue(store.all().isEmpty()); assertFalse(store.wasDelivered("id"))
        }
    }
    @Test fun thumbnailTombstoneOutlivesAlreadyQueuedVideo() {
        store().use { store ->
            val transport = Transport(); val scheduler = scheduler(store, transport)
            scheduler.enqueue(packet(crypto, clock, "thumb", PacketKind.THUMBNAIL, expiry = clock.time + 100))
            scheduler.enqueue(packet(crypto, clock, "video", PacketKind.VIDEO, expiry = clock.time + 10_000, dependency = "thumb"))
            scheduler.tick(online); clock.advance(101)
            assertTrue(store.wasDelivered("thumb")); assertTrue(scheduler.tick(online)); assertEquals("video", transport.sent.last().id)
        }
    }
}
