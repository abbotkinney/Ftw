package com.ftw.ring.camera

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

class SecureTokenStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "ftw-ring-sync-token.bin")
    private val key: javax.crypto.SecretKey
        get() {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return (store.getKey(KEY_ALIAS, null) as? javax.crypto.SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        }
    fun save(token: String, expiresInSeconds: Long = DEFAULT_TTL_SECONDS) {
        require(token.isNotBlank())
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val payload = JSONObject().put("token", token).put("expiresAt", System.currentTimeMillis() + expiresInSeconds * 1000L).toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.outputStream().buffered().use { it.write(iv); it.write(cipher.doFinal(payload.toByteArray(Charsets.UTF_8))) }
        check(temporary.renameTo(file)) { "Could not persist sync token" }
    }
    private fun readPayload(): String? {
        return try {
            if (!file.isFile) return null
            file.inputStream().buffered().use { input ->
                val iv = ByteArray(12)
                if (input.read(iv) != iv.size) return null
                val encrypted = input.readBytes()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
                String(cipher.doFinal(encrypted), Charsets.UTF_8).takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) { null }
    }
    fun read(): String? {
        val raw = readPayload() ?: return null
        return try { JSONObject(raw).optString("token").takeIf { it.isNotBlank() } } catch (_: Exception) { raw.takeIf { it.isNotBlank() } }
    }
    fun expiresAt(): Long {
        val raw = readPayload() ?: return 0L
        return try { JSONObject(raw).optLong("expiresAt", 0L) } catch (_: Exception) { 0L }
    }
    fun isExpired(now: Long = System.currentTimeMillis()): Boolean = expiresAt() in 1..now
    fun clear() { file.delete() }
    companion object { private const val KEY_ALIAS = "ftw-ring-sync-token-v1"; const val DEFAULT_TTL_SECONDS = 15 * 60L }
}
