package com.ftw.connectivity.core

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.*
import java.security.MessageDigest

data class RelayQuotaState(val windowStartMillis: Long, val usedBytes: Long)
/** save must durably and atomically replace the state before returning; use a dedicated single writer. */
interface RelayQuotaStateStore {
    fun load(): RelayQuotaState?
    fun save(state: RelayQuotaState)
}

/** Fixed 56-byte quota record; contains counters, never application plaintext or key material. */
class FileRelayQuotaStateStore(directory: Path) : RelayQuotaStateStore, AutoCloseable {
    private val directory = directory.toAbsolutePath().normalize()
    private val file = this.directory.resolve("quota.bin")
    private val channel: FileChannel
    private val lock: FileLock
    private var closed = false
    init {
        Files.createDirectories(this.directory)
        val lockFile = this.directory.resolve("quota.lock")
        require(!Files.isSymbolicLink(this.directory) && !Files.isSymbolicLink(file) && !Files.isSymbolicLink(lockFile))
        channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        try { lock = channel.tryLock() ?: throw IllegalStateException("Quota store already open") }
        catch (e: Exception) { channel.close(); throw e }
    }
    @Synchronized override fun load(): RelayQuotaState? {
        check(!closed)
        if (!Files.exists(file)) return null
        if (Files.size(file) != 56L) throw IOException("Invalid quota record length")
        val bytes = ByteArray(56)
        FileChannel.open(file, StandardOpenOption.READ).use { input ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) if (input.read(buffer) < 0) throw IOException("Truncated quota record")
        }
        val body = bytes.copyOfRange(0, 24)
        if (!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(body), bytes.copyOfRange(24, 56)))
            throw IOException("Invalid quota checksum")
        val buffer = ByteBuffer.wrap(body)
        require(buffer.int == 0x46545751 && buffer.int == 1)
        return RelayQuotaState(buffer.long, buffer.long).also { require(it.windowStartMillis >= 0 && it.usedBytes >= 0) }
    }
    @Synchronized override fun save(state: RelayQuotaState) {
        check(!closed); require(state.windowStartMillis >= 0 && state.usedBytes >= 0)
        val body = ByteBuffer.allocate(24).putInt(0x46545751).putInt(1).putLong(state.windowStartMillis).putLong(state.usedBytes).array()
        val bytes = body + MessageDigest.getInstance("SHA-256").digest(body)
        val tmp = Files.createTempFile(directory, "quota-", ".tmp")
        try {
            FileChannel.open(tmp, StandardOpenOption.WRITE).use { out ->
                val buffer = ByteBuffer.wrap(bytes); while (buffer.hasRemaining()) out.write(buffer); out.force(true)
            }
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            FileChannel.open(directory, StandardOpenOption.READ).use { it.force(true) }
        } finally { Files.deleteIfExists(tmp) }
    }
    @Synchronized override fun close() { if (!closed) { closed = true; lock.release(); channel.close() } }
}
