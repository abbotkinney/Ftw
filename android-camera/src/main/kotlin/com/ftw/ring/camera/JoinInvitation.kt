package com.ftw.ring.camera

import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.security.SecureRandom
import java.util.UUID

/** A short-lived parent-signed invitation. It carries no Wi-Fi password or private key. */
data class JoinInvitation(
    val networkId: String,
    val parentDeviceId: String,
    val parentPublicKey: String,
    val childRole: String,
    val expiresAt: Long,
    val nonce: String,
    val transports: List<String>,
    val transportSecret: String,
    val proof: String,
) {
    fun canonical(): String = listOf(networkId, parentDeviceId, parentPublicKey, childRole, expiresAt.toString(), nonce, transports.joinToString(","), transportSecret).joinToString("\n")
    fun isExpired(now: Long = System.currentTimeMillis()): Boolean = expiresAt <= now
    fun toJson(): String = JSONObject().apply {
        put("version", 1); put("network_id", networkId); put("parent_device_id", parentDeviceId)
        put("parent_public_key", parentPublicKey); put("child_role", childRole); put("expires_at", expiresAt)
        put("nonce", nonce); put("transports", transports); put("transport_secret", transportSecret); put("proof", proof)
    }.toString()
    fun deepLink(): String = "ftw://join?invite=" + encode(toJson())

    fun verify(): Boolean {
        if (isExpired() || networkId.isBlank() || parentDeviceId.isBlank() || nonce.isBlank()) return false
        return runCatching {
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(parentPublicKey, Base64.DEFAULT)))
            Signature.getInstance("SHA256withECDSA").apply {
                initVerify(key); update(canonical().toByteArray(StandardCharsets.UTF_8))
            }.verify(Base64.decode(proof, Base64.DEFAULT))
        }.getOrDefault(false)
    }

    companion object {
        private fun encode(value: String): String = Base64.encodeToString(value.toByteArray(StandardCharsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        fun create(identity: DeviceIdentityStore, networkId: String, expiresAt: Long, role: String = "member"): JoinInvitation {
            val parentKey = identity.publicKeyBase64(); val nonce = UUID.randomUUID().toString()
            val transports = listOf("wifi_aware", "ble", "local_wifi", "internet")
            val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val transportSecret = Base64.encodeToString(secret, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            secret.fill(0)
            val draft = JoinInvitation(networkId, identity.deviceId, parentKey, role, expiresAt, nonce, transports, transportSecret, "")
            return draft.copy(proof = identity.sign(draft.canonical().toByteArray(StandardCharsets.UTF_8)))
        }
        fun fromUri(uri: Uri): JoinInvitation? = uri.getQueryParameter("invite")?.let { encoded ->
            runCatching {
                val json = JSONObject(String(Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), StandardCharsets.UTF_8))
                val transports = buildList { val array = json.optJSONArray("transports"); if (array != null) for (i in 0 until array.length()) add(array.optString(i)) }
                JoinInvitation(json.getString("network_id"), json.getString("parent_device_id"), json.getString("parent_public_key"), json.getString("child_role"), json.getLong("expires_at"), json.getString("nonce"), transports, json.getString("transport_secret"), json.getString("proof"))
            }.getOrNull()
        }
    }
}
