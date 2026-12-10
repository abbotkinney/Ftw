package com.ftw.connectivity.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.nio.file.Files

class RelayProtocolTest {
    @get:Rule val temp = TemporaryFolder()
    private val clock = TestClock()
    private val keys = TestKeys()
    private val crypto = PacketCrypto(keys, clock)
    private val environment = RelayEnvironment(true, 70, ConnectivitySnapshot()) // No Internet required.
    private val destination = "https://endpoint.invalid/ingest"
    private val allPeers = setOf("A", "B", "C", "D")
    private val policy = RelayPolicy(true, allPeers, setOf(destination))
    private val authenticator = RelayPeerAuthenticator { credential ->
        mapOf("session-A" to "A", "session-B" to "B", "session-C" to "C")[String(credential)]
    }
    private class Transport : RelayTransport {
        val sent = mutableListOf<RelayFrame>()
        var accept = false
        var wrongReceipt = false
        override fun send(peerId: String, frame: RelayFrame): RelaySendResult {
            sent += frame
            return if (accept) RelaySendResult.CustodyAccepted(if (wrongReceipt) "wrong" else OpaqueRelay.replayId(frame.packet, "A")) else RelaySendResult.Retry
        }
    }
    private fun store() = FilePacketStore(temp.newFolder().toPath(), clock = clock)
    private fun relay(id: String, store: PacketStore, transport: RelayTransport = Transport(), quota: RelayQuota = RelayQuota(1_000_000),
                      selectedPolicy: RelayPolicy = policy, selectedCrypto: PacketCrypto = crypto) =
        OpaqueRelay(id, selectedPolicy, authenticator, keys, selectedCrypto, store, transport, quota, clock)
    private fun frame(origin: PacketStore, packet: QueuedPacket = packet(crypto, clock)): RelayFrame =
        relay("A", origin).originate(packet, "B", environment)
    private fun session(id: String) = "session-$id".toByteArray()

    @Test fun offlineLocalRelayRequiresExplicitOptInAuthenticatedPeerAndAllowlistedDestination() {
        store().use { origin -> store().use { custody ->
            val f = frame(origin); val receiver = relay("B", custody)
            assertTrue(receiver.receive(session("A"), f, environment) is RelayReceiveResult.CustodyAccepted)
            assertFalse(custody.all().isEmpty())
            assertTrue(receiver.receive("A".toByteArray(), f, environment) is RelayReceiveResult.Refused)
            assertTrue(receiver.receive(session("C"), f, environment) is RelayReceiveResult.Refused)
            assertTrue(receiver.receive(session("A"), f, environment.copy(userOptedIn = false)) is RelayReceiveResult.Refused)
            assertTrue(relay("B", custody, selectedPolicy = policy.copy(optedIn = false)).receive(session("A"), f, environment) is RelayReceiveResult.Refused)
            assertTrue(relay("B", custody, selectedPolicy = policy.copy(allowedPeers = setOf("C"))).receive(session("A"), f, environment) is RelayReceiveResult.Refused)
            assertTrue(relay("B", custody, selectedPolicy = policy.copy(allowedDestinations = emptySet())).receive(session("A"), f, environment) is RelayReceiveResult.Refused)
        } }
    }
    @Test fun relayCanAuthenticateAndForwardWithoutAnyDecryptionKeys() {
        val publicOnly = object : PacketKeyProvider {
            override fun recipientEncryptionKey(recipientId: String, keyId: String): RecipientKey? = throw AssertionError("Relay must never obtain AES keys")
            override fun deviceSigningKey(senderId: String, keyId: String): java.security.PrivateKey? = null
            override fun deviceVerificationKey(senderId: String, keyId: String) = keys.deviceVerificationKey(senderId, keyId)
        }
        store().use { origin -> store().use { custody ->
            val transport = Transport(); val receiver = relay("B", custody, transport, selectedCrypto = PacketCrypto(publicOnly, clock))
            val f = frame(origin)
            assertTrue(receiver.receive(session("A"), f, environment) is RelayReceiveResult.CustodyAccepted)
            assertTrue(receiver.forwardOne("C", environment))
            assertArrayEquals(f.packet.encryptedPayload, transport.sent.single().packet.encryptedPayload)
        } }
    }
    @Test fun pendingAndForwardedReplayCacheSurviveRestart() {
        val dir = temp.newFolder().toPath()
        store().use { origin ->
            val f = frame(origin); val id = OpaqueRelay.replayId(f.packet, "A")
            FilePacketStore(dir, clock = clock).use { custody ->
                assertEquals(RelayReceiveResult.CustodyAccepted(id, false), relay("B", custody).receive(session("A"), f, environment))
            }
            FilePacketStore(dir, clock = clock).use { custody ->
                val transport = Transport().apply { accept = true }; val receiver = relay("B", custody, transport)
                assertEquals(RelayReceiveResult.CustodyAccepted(id, true), receiver.receive(session("A"), f, environment))
                assertEquals(1, custody.all().size); assertTrue(receiver.forwardOne("C", environment))
                assertTrue(custody.wasDelivered(id)); assertTrue(custody.all().isEmpty())
            }
            FilePacketStore(dir, clock = clock).use { custody ->
                assertEquals(RelayReceiveResult.CustodyAccepted(id, true), relay("B", custody).receive(session("A"), f, environment))
            }
        }
    }
    @Test fun lossAndWrongCustodyReceiptDoNotPoisonReplayOrFinalDelivery() {
        store().use { origin -> store().use { custody ->
            val p = packet(crypto, clock); origin.put(p)
            val f = frame(origin, p); val id = OpaqueRelay.replayId(p, "A")
            val transport = Transport(); val receiver = relay("B", custody, transport)
            receiver.receive(session("A"), f, environment)
            assertTrue(receiver.forwardOne("C", environment)); assertFalse(custody.wasDelivered(id)); assertEquals(1, custody.all().size)
            assertFalse(receiver.forwardOne("C", environment)); clock.advance(1_000)
            assertEquals(RelayReceiveResult.CustodyAccepted(id, true), receiver.receive(session("A"), f, environment))
            transport.accept = true; transport.wrongReceipt = true
            assertTrue(receiver.forwardOne("C", environment)); assertFalse(custody.wasDelivered(id)); clock.advance(2_000)
            transport.wrongReceipt = false; assertTrue(receiver.forwardOne("C", environment))
            assertTrue(custody.wasDelivered(id)); assertFalse(origin.wasDelivered(p.id)); assertEquals(p.id, origin.all().single().id)
        } }
    }
    @Test fun lossRetryOffsetAndCooldownPersistAcrossRestart() {
        val dir = temp.newFolder().toPath()
        store().use { origin ->
            val f = frame(origin)
            FilePacketStore(dir, clock = clock).use { custody ->
                val receiver = relay("B", custody); receiver.receive(session("A"), f, environment); receiver.forwardOne("C", environment)
                assertEquals(1, custody.all().single().attempts)
            }
            FilePacketStore(dir, clock = clock).use { custody ->
                val receiver = relay("B", custody)
                assertFalse(receiver.forwardOne("C", environment)); clock.advance(1_000)
                assertTrue(receiver.forwardOne("C", environment)); assertEquals(2, custody.all().single().attempts)
            }
        }
    }
    @Test fun hopTamperingTruncationAndExpiredTtlFailClosed() {
        store().use { origin -> store().use { custody ->
            val f = frame(origin); val receiver = relay("B", custody)
            val signature = f.hops.single().signature.copyOf(); signature[signature.lastIndex] = (signature.last().toInt() xor 1).toByte()
            for (bad in listOf(f.copy(hops = listOf(f.hops.single().copy(signature = signature))),
                f.copy(hops = listOf(f.hops.single().copy(deadlineMillis = f.hops.single().deadlineMillis + 1))),
                f.copy(hops = listOf(f.hops.single().copy(receiver = "D"))), f.copy(hops = emptyList()))) {
                assertTrue(receiver.receive(session("A"), bad, environment) is RelayReceiveResult.Refused)
            }
            val encoded = RelayWire.encode(f); assertThrows(IllegalArgumentException::class.java) { RelayWire.decode(encoded + byteArrayOf(1)) }
            clock.time = f.hops.single().deadlineMillis
            assertTrue(receiver.receive(session("A"), f, environment) is RelayReceiveResult.Refused)
        } }
    }
    @Test fun maxHopsAndLoopsAreEnforcedWithoutDeletingCustody() {
        store().use { origin -> store().use { atB -> store().use { atC ->
            val f = frame(origin); val transport = Transport(); val b = relay("B", atB, transport)
            b.receive(session("A"), f, environment)
            assertFalse(b.forwardOne("A", environment)); assertTrue(b.forwardOne("C", environment))
            val forwarded = transport.sent.single()
            val c = relay("C", atC, selectedPolicy = policy.copy(maxHops = 1))
            assertTrue(c.receive(session("B"), forwarded, environment) is RelayReceiveResult.Refused)
            val c2 = relay("C", atC, selectedPolicy = policy.copy(maxHops = 2))
            assertTrue(c2.receive(session("B"), forwarded, environment) is RelayReceiveResult.CustodyAccepted)
            assertFalse(c2.forwardOne("D", environment)); assertEquals(1, atC.all().size)
        } } }
    }
    @Test fun bandwidthAndBatteryQuotaReservationsAreAtomic() {
        val quota = RelayQuota(10)
        val pool = Executors.newFixedThreadPool(8)
        val futures = (1..100).map { pool.submit<Boolean> { quota.reserve(1, clock.time, 60, 30) } }
        assertEquals(10, futures.count { it.get(30, TimeUnit.SECONDS) }); pool.shutdown(); pool.awaitTermination(30, TimeUnit.SECONDS)
        assertEquals(10L, quota.used()); assertFalse(quota.reserve(1, clock.time, 60, 30))
        assertFalse(quota.reserve(1, clock.time + 60 * 60_000, 29, 30))
        assertTrue(quota.reserve(1, clock.time + 60 * 60_000, 30, 30))
    }
    @Test fun bandwidthQuotaSurvivesRestartAndClockRollbackCannotResetIt() {
        val dir = temp.newFolder().toPath()
        FileRelayQuotaStateStore(dir).use { state ->
            val quota = RelayQuota(10, 10_000, state)
            assertTrue(quota.reserve(7, clock.time, 80, 30))
        }
        FileRelayQuotaStateStore(dir).use { state ->
            val quota = RelayQuota(10, 10_000, state)
            assertEquals(7L, quota.used()); assertFalse(quota.reserve(4, clock.time, 80, 30))
            assertFalse(quota.reserve(1, clock.time - 1, 80, 30))
            assertTrue(quota.reserve(3, clock.time, 80, 30))
            clock.advance(10_000); assertTrue(quota.reserve(10, clock.time, 80, 30))
        }
    }
    @Test fun quotaCorruptionFailsClosed() {
        val dir = temp.newFolder().toPath()
        FileRelayQuotaStateStore(dir).use { RelayQuota(10, stateStore = it).reserve(1, clock.time, 80, 30) }
        Files.write(dir.resolve("quota.bin"), byteArrayOf(1, 2, 3))
        FileRelayQuotaStateStore(dir).use { state -> assertThrows(java.io.IOException::class.java) { RelayQuota(10, stateStore = state) } }
    }
    @Test fun quotaRefusalDoesNotGrantCustodyAndLowBatteryDoesNotForward() {
        store().use { origin -> store().use { custody ->
            val f = frame(origin)
            assertTrue(relay("B", custody, quota = RelayQuota(1)).receive(session("A"), f, environment) is RelayReceiveResult.Refused)
            assertTrue(custody.all().isEmpty())
            val receiver = relay("B", custody); receiver.receive(session("A"), f, environment)
            assertFalse(receiver.forwardOne("C", environment.copy(batteryPercent = 29)))
            assertFalse(receiver.forwardOne("C", environment.copy(userOptedIn = false)))
            assertFalse(receiver.forwardOne("unknown", environment))
        } }
    }
    @Test fun bulkVideoRelayIsRefusedEvenWithInternetAndValidSignature() {
        store().use { origin -> store().use { custody ->
            val p = packet(crypto, clock, "video", PacketKind.VIDEO, dependency = "thumb")
            val f = frame(origin, p)
            assertTrue(relay("B", custody).receive(session("A"), f, environment.copy(connectivity = online)) is RelayReceiveResult.Refused)
        } }
    }
}
