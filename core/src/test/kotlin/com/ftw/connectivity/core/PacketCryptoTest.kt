package com.ftw.connectivity.core

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyGenerator

class PacketCryptoTest {
    private val clock = TestClock()
    private val keys = TestKeys()
    private val crypto = PacketCrypto(keys, clock)

    @Test fun roundTripAuthenticatesHeaderAndRecipient() {
        val plaintext = "Private emergency metadata".toByteArray()
        val metadata = PacketMetadata("id", PacketKind.EMERGENCY, "event", "dest", clock.time, clock.time + 60_000)
        val identity = PacketIdentity("A", "server", "aes-1", "sign-1")
        val packet = crypto.seal(metadata, identity, plaintext)
        assertArrayEquals(plaintext, crypto.decrypt(packet, "server", "dest"))
        assertEquals(metadata, crypto.verify(packet).metadata); assertEquals(identity, crypto.verify(packet).identity)
        assertFalse(String(packet.encryptedPayload, Charsets.ISO_8859_1).contains("Private emergency metadata"))
    }
    @Test fun tamperedCiphertextSignatureNonceAndHeaderAreRejected() {
        val p = packet(crypto, clock)
        val headerLength = ByteBuffer.wrap(p.encryptedPayload).getInt(4)
        val cipherOffset = 8 + headerLength + 4
        for (index in listOf(15, 8 + headerLength - 1, cipherOffset + 3, p.encryptedPayload.lastIndex)) {
            val bytes = p.encryptedPayload.copyOf(); bytes[index] = (bytes[index].toInt() xor 1).toByte()
            assertThrows(PacketAuthenticationException::class.java) { crypto.verify(p.copy(encryptedPayload = bytes)) }
        }
    }
    @Test fun swappedOuterDestinationExpiryIdentityOrKindCannotBeAuthenticated() {
        val p = packet(crypto, clock)
        for (changed in listOf(p.copy(destination = "evil"), p.copy(id = "other"), p.copy(eventId = "other-event"),
            p.copy(expiresAtMillis = p.expiresAtMillis + 1), p.copy(kind = PacketKind.HEALTH))) {
            assertThrows(PacketAuthenticationException::class.java) { crypto.verify(changed) }
        }
        assertThrows(PacketAuthenticationException::class.java) { crypto.decrypt(p, "wrong", p.destination) }
        assertThrows(PacketAuthenticationException::class.java) { crypto.decrypt(p, "server", "wrong") }
    }
    @Test fun unknownSenderAndRecipientKeysHaveNoFallback() {
        val p = packet(crypto, clock)
        keys.signing.remove("A")
        assertThrows(PacketAuthenticationException::class.java) { crypto.verify(p) }
        assertThrows(PacketAuthenticationException::class.java) {
            crypto.seal(PacketMetadata("x", PacketKind.EMERGENCY, "e", "d", clock.time, clock.time + 100),
                PacketIdentity("B", "unknown", "aes-1", "sign-1"), byteArrayOf(1))
        }
    }
    @Test fun publicKeyOnlyVerifierDoesNotNeedAnyRecipientEncryptionKey() {
        val p = packet(crypto, clock)
        val publicOnly = object : PacketKeyProvider {
            override fun recipientEncryptionKey(recipientId: String, keyId: String): RecipientKey? = null
            override fun deviceSigningKey(senderId: String, keyId: String): java.security.PrivateKey? = null
            override fun deviceVerificationKey(senderId: String, keyId: String) = keys.deviceVerificationKey(senderId, keyId)
        }
        assertEquals("A", PacketCrypto(publicOnly, clock).verify(p).identity.senderId)
        assertThrows(PacketAuthenticationException::class.java) { PacketCrypto(publicOnly, clock).decrypt(p, "server", p.destination) }
    }
    @Test fun noncesAreFreshAndEmptyPlaintextIsAuthenticated() {
        val p1 = packet(crypto, clock, payloadBytes = 0); val p2 = packet(crypto, clock, payloadBytes = 0)
        assertFalse(crypto.verify(p1).nonce.contentEquals(crypto.verify(p2).nonce))
        assertFalse(p1.encryptedPayload.contentEquals(p2.encryptedPayload))
        assertArrayEquals(byteArrayOf(), crypto.decrypt(p1, "server", p1.destination))
    }
    @Test fun weakOrIncorrectKeysAreRejected() {
        val weak = KeyGenerator.getInstance("AES").apply { init(128) }.generateKey()
        val weakProvider = object : PacketKeyProvider by keys {
            override fun recipientEncryptionKey(recipientId: String, keyId: String) = RecipientKey(weak, 256)
        }
        assertThrows(IllegalArgumentException::class.java) { packet(PacketCrypto(weakProvider, clock), clock) }
        keys.signing["A"] = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }.generateKeyPair()
        assertThrows(IllegalArgumentException::class.java) { packet(crypto, clock) }
    }
    @Test fun expiryAndMaximumLifetimeAreEnforced() {
        val p = packet(crypto, clock, expiry = clock.time + 10)
        clock.advance(10); assertThrows(PacketAuthenticationException::class.java) { crypto.verify(p) }
        assertThrows(IllegalArgumentException::class.java) { packet(crypto, clock, expiry = clock.time + 8L * 24 * 60 * 60_000) }
    }
    @Test fun hugeLengthsTruncationAndTrailingBytesFailBeforeUnboundedAllocation() {
        val p = packet(crypto, clock); val huge = p.encryptedPayload.copyOf(); ByteBuffer.wrap(huge).putInt(4, Int.MAX_VALUE)
        for (bytes in listOf(huge, p.encryptedPayload.copyOf(7), p.encryptedPayload + byteArrayOf(1)))
            assertThrows(PacketAuthenticationException::class.java) { crypto.verify(p.copy(encryptedPayload = bytes)) }
    }
}
