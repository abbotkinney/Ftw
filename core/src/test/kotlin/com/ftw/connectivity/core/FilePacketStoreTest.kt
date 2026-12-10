package com.ftw.connectivity.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.nio.ByteBuffer

class FilePacketStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val clock = TestClock()
    private val crypto = PacketCrypto(TestKeys(), clock)
    private fun directory() = temp.newFolder().toPath()

    @Test fun restartResumesOffsetsAttemptsAndDeliveryTombstones() {
        val dir = directory()
        val p = packet(crypto, clock, "pending")
        FilePacketStore(dir, clock = clock).use {
            it.put(p.copy(offset = 10, attempts = 3, nextAttemptAtMillis = 5_000))
            it.markDelivered("thumbnail", 80_000)
        }
        FilePacketStore(dir, clock = clock).use {
            val recovered = it.all().single()
            assertEquals(10L, recovered.offset); assertEquals(3, recovered.attempts)
            assertEquals(5_000L, recovered.nextAttemptAtMillis)
            assertArrayEquals(p.encryptedPayload, recovered.encryptedPayload)
            assertTrue(it.wasDelivered("thumbnail"))
        }
    }
    @Test fun boundedQueueRejectsNewPacketWithoutEviction() {
        FilePacketStore(directory(), StoreLimits(maxPackets = 1), clock).use {
            val emergency = packet(crypto, clock, "emergency")
            it.put(emergency)
            assertThrows(StoreCapacityException::class.java) { it.put(packet(crypto, clock, "new")) }
            assertEquals(listOf("emergency"), it.all().map { p -> p.id })
        }
    }
    @Test fun byteAndPayloadBoundsRejectWithoutChangingState() {
        val p = packet(crypto, clock)
        FilePacketStore(directory(), StoreLimits(maxQueuedBytes = p.encryptedPayload.size.toLong()), clock).use {
            it.put(p)
            assertThrows(StoreCapacityException::class.java) { it.put(packet(crypto, clock, "other")) }
            assertEquals(1, it.all().size)
        }
        FilePacketStore(directory(), StoreLimits(maxPayloadBytes = 1), clock).use {
            assertThrows(IllegalArgumentException::class.java) { it.put(p) }; assertTrue(it.all().isEmpty())
        }
    }
    @Test fun callersCannotMutateStoredCiphertext() {
        FilePacketStore(directory(), clock = clock).use {
            val p = packet(crypto, clock); val expected = p.encryptedPayload.copyOf()
            it.put(p); p.encryptedPayload.fill(0)
            it.all().single().encryptedPayload.fill(1)
            assertArrayEquals(expected, it.all().single().encryptedPayload)
        }
    }
    @Test fun liveIdsCannotBeReplacedWithDifferentCiphertextAndDeliveredIdsDeduplicate() {
        FilePacketStore(directory(), clock = clock).use {
            val p = packet(crypto, clock); it.put(p)
            assertThrows(IllegalArgumentException::class.java) { it.put(packet(crypto, clock)) }
            it.markDelivered(p.id, p.expiresAtMillis)
            assertTrue(it.all().isEmpty()); assertTrue(it.wasDelivered(p.id))
            assertThrows(IllegalArgumentException::class.java) { it.put(p) }
        }
    }
    @Test fun expiredCleanupNeverMarksDeliveryAndTombstonesPrune() {
        val dir = directory()
        FilePacketStore(dir, clock = clock).use {
            it.put(packet(crypto, clock, "expired", expiry = clock.time + 10))
            it.markDelivered("old", clock.time + 10)
            clock.advance(10); it.cleanupExpired()
            assertFalse(it.wasDelivered("old")); assertFalse(it.wasDelivered("expired")); assertTrue(it.all().isEmpty())
            it.put(packet(crypto, clock, "old"))
        }
        FilePacketStore(dir, clock = clock).use { assertEquals("old", it.all().single().id) }
    }
    @Test fun tombstoneCapacityDoesNotDeleteUnacknowledgedWork() {
        FilePacketStore(directory(), StoreLimits(maxTombstones = 1), clock).use {
            it.markDelivered("first", 100_000); it.put(packet(crypto, clock, "second"))
            assertThrows(StoreCapacityException::class.java) { it.markDelivered("second", 100_000) }
            assertEquals("second", it.all().single().id); assertFalse(it.wasDelivered("second"))
        }
    }
    @Test fun corruptionFailsClosedInsteadOfReturningAnEmptyQueue() {
        val dir = directory()
        FilePacketStore(dir, clock = clock).use { it.put(packet(crypto, clock)) }
        val file = dir.resolve("packets.bin"); val bytes = Files.readAllBytes(file); bytes[20] = (bytes[20].toInt() xor 1).toByte()
        Files.write(file, bytes)
        assertThrows(CorruptStoreException::class.java) { FilePacketStore(dir, clock = clock).close() }
    }
    @Test fun maliciousCountIsBoundedEvenWithAValidChecksum() {
        val dir = directory()
        FilePacketStore(dir, clock = clock).use { it.put(packet(crypto, clock)) }
        val file = dir.resolve("packets.bin"); val bytes = Files.readAllBytes(file)
        ByteBuffer.wrap(bytes).putInt(8, Int.MAX_VALUE)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes.copyOf(bytes.size - 32))
        hash.copyInto(bytes, bytes.size - 32); Files.write(file, bytes)
        assertThrows(CorruptStoreException::class.java) { FilePacketStore(dir, clock = clock).close() }
    }
    @Test fun secondWriterIsRejectedAndStaleTempFileDoesNotOverrideAtomicSnapshot() {
        val dir = directory()
        FilePacketStore(dir, clock = clock).use {
            it.put(packet(crypto, clock))
            assertThrows(IllegalStateException::class.java) { FilePacketStore(dir, clock = clock).close() }
        }
        Files.write(dir.resolve("packets-abandoned.tmp"), byteArrayOf(1, 2, 3), StandardOpenOption.CREATE)
        FilePacketStore(dir, clock = clock).use { assertEquals("id", it.all().single().id) }
    }
    @Test fun concurrentPutsHaveNoLostUpdates() {
        FilePacketStore(directory(), StoreLimits(maxPackets = 50), clock).use { store ->
            val input = (1..30).map { packet(crypto, clock, "id-$it") }
            val pool = Executors.newFixedThreadPool(6)
            val futures = input.map { p -> pool.submit { store.put(p) } }
            futures.forEach { it.get(30, TimeUnit.SECONDS) }; pool.shutdown()
            assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS)); assertEquals(30, store.all().size)
        }
    }
}
