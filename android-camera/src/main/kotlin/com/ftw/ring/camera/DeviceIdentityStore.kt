package com.ftw.ring.camera

import android.content.Context
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID

class DeviceIdentityStore(context: Context) {
    private val preferences = context.getSharedPreferences("ftw-ring-device-identity", Context.MODE_PRIVATE)
    private val keyStore: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val deviceId: String = preferences.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also { preferences.edit().putString(KEY_DEVICE_ID, it).apply() }

    init {
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply {
                initialize(ECGenParameterSpec("secp256r1"))
                generateKeyPair()
            }
        }
    }

    fun publicKeyBase64(): String = Base64.encodeToString(keyStore.getCertificate(KEY_ALIAS).publicKey.encoded, Base64.NO_WRAP)

    fun fingerprint(): String = MessageDigest.getInstance("SHA-256").digest(keyStore.getCertificate(KEY_ALIAS).publicKey.encoded).joinToString(":") { "%02x".format(it) }

    fun sign(canonicalBytes: ByteArray): String {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(keyStore.getKey(KEY_ALIAS, null) as java.security.PrivateKey)
        signature.update(canonicalBytes)
        return Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
    }

    fun enrollmentRequest(protocolVersion: Int = 1): String {
        val canonical = "v=$protocolVersion\ndevice_id=$deviceId\npublic_key=${publicKeyBase64()}"
        val request = org.json.JSONObject().apply {
            put("protocol_version", protocolVersion)
            put("device_id", deviceId)
            put("public_key", publicKeyBase64())
            put("public_key_fingerprint", fingerprint())
            put("signature_algorithm", "SHA256withECDSA")
            put("proof", sign(canonical.toByteArray(StandardCharsets.UTF_8)))
        }
        return request.toString()
    }

    companion object { private const val KEY_ALIAS = "ftw-ring-device-signing-v1"; private const val KEY_DEVICE_ID = "device_id" }
}
