package com.ftw.ring.camera

import android.content.Context
import android.media.MediaMetadataRetriever
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.io.File

class EventReconciliationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val database = CameraDatabase.open(applicationContext)
        return try {
            recoverOrphanRecordings(database)
            val queue = OfflineEventQueue(database)
            database.events().all().forEach { event ->
                val clip = File(event.clipPath)
                when {
                    !clip.isFile -> database.events().updateState(event.id, EventState.CORRUPT, event.attempts, "Encrypted clip is missing")
                    !EncryptedClipStore.hasEnvelopeHeader(clip) -> database.events().updateState(event.id, EventState.CORRUPT, event.attempts, "Encrypted clip header is invalid")
                    event.state == EventState.LOCAL_PENDING || event.state == EventState.SYNCING -> queue.markReady(event)
                }
            }
            Result.success()
        } catch (_: Exception) { Result.retry() } finally { database.close() }
    }

    private suspend fun recoverOrphanRecordings(database: CameraDatabase) {
        val cutoff = System.currentTimeMillis() - 10 * 60 * 1000L
        val store = EncryptedClipStore()
        applicationContext.cacheDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("event-") && it.extension == "mp4" && it.lastModified() < cutoff }
            ?.forEach { source ->
                val id = "recovered-${source.nameWithoutExtension}"
                if (database.events().find(id) != null) { source.delete(); return@forEach }
                val target = File(LocalStorageEngine(applicationContext, database).root, "$id.ftwclip")
                try {
                    store.encrypt(source, target)
                    val duration = readDurationMs(source)
                    database.events().insert(CameraEvent(id = id, createdAt = source.lastModified(), clipPath = target.absolutePath, thumbnailPath = null, durationMs = duration, state = EventState.READY_TO_SYNC))
                    source.delete()
                } catch (_: Exception) {
                    target.delete()
                    // Preserve the source for a later retry; a failed recovery must not destroy footage.
                }
            }
    }

    private fun readDurationMs(file: File): Long = try {
        MediaMetadataRetriever().run {
            setDataSource(file.absolutePath)
            val value = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            release()
            value
        }
    } catch (_: Exception) { 0L }
}
