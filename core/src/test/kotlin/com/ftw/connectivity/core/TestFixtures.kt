package com.ftw.connectivity.core

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyGenerator

internal class TestClock(var time: Long = 1_000) : MillisClock {
    override fun now() = time
    fun advance(millis: Long) { time += millis }
}
internal class TestKeys : PacketKeyProvider, RelayKeyProvider {
    val signing: MutableMap<String, KeyPair> = mutableMapOf()
    val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    init { for (id in listOf("A", "B", "C", "D")) signing[id] = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair() }
    override fun recipientEncryptionKey(recipientId: String, keyId: String): RecipientKey? =
        if (recipientId == "server" && keyId == "aes-1") RecipientKey(aes, 256) else null
    override fun deviceSigningKey(senderId: String, keyId: String): PrivateKey? = if (keyId == "sign-1") signing[senderId]?.private else null
    override fun deviceVerificationKey(senderId: String, keyId: String): PublicKey? = if (keyId == "sign-1") signing[senderId]?.public else null
    override fun signingKey(peerId: String): PrivateKey? = signing[peerId]?.private
    override fun verificationKey(peerId: String): PublicKey? = signing[peerId]?.public
}
internal fun packet(crypto: PacketCrypto, clock: TestClock, id: String = "id", kind: PacketKind = PacketKind.EMERGENCY,
                    expiry: Long = clock.time + 60_000, payloadBytes: Int = 30, dependency: String? = null): QueuedPacket =
    crypto.seal(PacketMetadata(id, kind, "event", "https://endpoint.invalid/ingest", clock.time, expiry, dependency),
        PacketIdentity("A", "server", "aes-1", "sign-1"), ByteArray(payloadBytes) { (it % 251).toByte() })
internal val online = ConnectivitySnapshot(authorized = true, internetValidated = true, endpointReachable = true,
    captivePortal = false, metered = false, reliable = true, networkId = "network-a")
internal val deterministicJitter = RetryJitter { 0 }
internal fun assertThrows(type: Class<out Throwable>, action: () -> Unit) {
    try { action(); org.junit.Assert.fail("Expected ${type.simpleName}") }
    catch (e: Throwable) { if (!type.isInstance(e)) throw e }
}
