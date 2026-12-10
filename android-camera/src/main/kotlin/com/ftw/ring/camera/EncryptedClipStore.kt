package com.ftw.ring.camera

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.*
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class EncryptedClipStore {
    private val key: SecretKey = run {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun encrypt(source: File, target: File) {
        require(source != target); val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        target.outputStream().buffered().use { out -> out.write(MAGIC); out.write(iv); CipherOutputStream(out, cipher).use { encrypted -> source.inputStream().use { it.copyTo(encrypted) } } }
        check(target.length() > 28)
    }
    fun decryptToTemp(source: File, temp: File): File {
        FileInputStream(source).buffered().use { input -> val magic = ByteArray(4); readExact(input, magic); require(magic.contentEquals(MAGIC)); val iv = ByteArray(12); readExact(input, iv)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
            CipherInputStream(input, cipher).use { decrypted -> temp.outputStream().use { decrypted.copyTo(it) } }
        }; return temp
    }
    private fun readExact(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val count = input.read(target, offset, target.size - offset)
            require(count > 0) { "Truncated encrypted clip" }
            offset += count
        }
    }
    companion object {
        private val MAGIC = byteArrayOf('F'.code.toByte(), 'T'.code.toByte(), 'W'.code.toByte(), '1'.code.toByte())
        private const val KEY_ALIAS = "ftw-ring-local-clips-v1"
        fun hasEnvelopeHeader(file: File): Boolean = try {
            file.inputStream().buffered().use { input ->
                val magic = ByteArray(4)
                input.read(magic) == magic.size && magic.contentEquals(MAGIC)
            }
        } catch (_: Exception) { false }
    }
}
