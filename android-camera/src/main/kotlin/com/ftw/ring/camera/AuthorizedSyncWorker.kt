package com.ftw.ring.camera

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.io.File

/** Metadata and opt-in encrypted-media sync. The worker never sends plaintext media. */
class AuthorizedSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val statusStore = SyncStatusStore(app)
        val authorization = SyncAuthorizationStore(app).read()
        if (!authorization.optedIn || authorization.endpoint.isBlank()) return Result.success()
        val tokenStore = SecureTokenStore(app)
        val token = tokenStore.read()
        if (token.isNullOrBlank()) {
            statusStore.update(statusStore.read().copy(lastSyncAt = System.currentTimeMillis(), lastError = "No sync token configured", authFailure = true))
            return Result.success()
        }
        if (tokenStore.isExpired()) {
            statusStore.update(statusStore.read().copy(lastSyncAt = System.currentTimeMillis(), lastError = "Sync token expired; replace it in Authorized synchronization", authFailure = true))
            return Result.success()
        }
        val database = CameraDatabase.open(app)
        return try {
            val policy = RetentionPolicyStore(app).read()
            val queue = OfflineEventQueue(database)
            val identity = DeviceIdentityStore(app)
            val encoder = MetadataEnvelopeFactory(identity)
            val metadataTransport = HttpsMetadataUploadTransport(authorization.endpoint, token, encoder)
            var status = statusStore.read().copy(lastSyncAt = System.currentTimeMillis(), lastError = null, authFailure = false)
            for (event in queue.pending().take(20)) {
                queue.markSyncing(event)
                try {
                    val result = metadataTransport.upload(encoder.create(event))
                    if (result.accepted) {
                        queue.markSynced(event, result)
                        status = status.copy(lastAcknowledgedAt = result.acknowledgedAt ?: status.lastAcknowledgedAt, acknowledgedCount = status.acknowledgedCount + 1)
                    } else {
                        val authFailure = result.httpCode == 401 || result.httpCode == 403
                        queue.markRetryableFailure(event, result.error ?: "metadata rejected")
                        status = status.copy(lastError = result.error ?: "metadata rejected", authFailure = authFailure)
                    }
                } catch (error: Exception) {
                    val message = error.message?.take(240) ?: error.javaClass.simpleName
                    queue.markRetryableFailure(event, message)
                    status = status.copy(lastError = message, authFailure = false)
                }
            }
            if (policy.uploadMedia) {
                val mediaTransport = HttpsMediaUploadTransport(authorization.endpoint, token, identity.deviceId)
                for (event in database.events().mediaPending().take(10)) {
                    var success = true
                    val clip = File(event.clipPath)
                    val videoResult = mediaTransport.upload(event, "video", clip, policy.serverRetentionDays)
                    if (!videoResult.accepted) { success = false; database.events().updateError(event.id, videoResult.error ?: "video upload failed"); status = status.copy(lastError = videoResult.error ?: "video upload failed") }
                    val thumbnail = event.thumbnailPath?.let(::File)
                    if (success && thumbnail != null) {
                        val thumbnailResult = mediaTransport.upload(event, "thumbnail", thumbnail, policy.serverRetentionDays)
                        if (!thumbnailResult.accepted) { success = false; database.events().updateError(event.id, thumbnailResult.error ?: "thumbnail upload failed"); status = status.copy(lastError = thumbnailResult.error ?: "thumbnail upload failed") }
                    }
                    if (success && policy.deleteLocalAfterMediaUpload) {
                        clip.delete(); thumbnail?.delete(); database.events().markLocalMediaDeleted(event.id)
                    }
                }
            }
            val pendingCount = database.events().pending().size + if (policy.uploadMedia) database.events().mediaPending().size else 0
            statusStore.update(status.copy(queueDepth = pendingCount))
            Result.success()
        } catch (error: Exception) {
            statusStore.update(statusStore.read().copy(lastSyncAt = System.currentTimeMillis(), lastError = error.message?.take(240) ?: error.javaClass.simpleName))
            Result.retry()
        } finally { database.close() }
    }
}
