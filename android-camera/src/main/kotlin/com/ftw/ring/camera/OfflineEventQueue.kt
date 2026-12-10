package com.ftw.ring.camera

/** Durable local outbox. It never deletes source media as a result of metadata acknowledgment. */
class OfflineEventQueue(private val database: CameraDatabase) {
    suspend fun pending(): List<CameraEvent> = database.events().pending()

    suspend fun markReady(event: CameraEvent) {
        database.events().updateState(event.id, EventState.READY_TO_SYNC, event.attempts, null)
    }

    suspend fun markSyncing(event: CameraEvent) {
        database.events().updateState(event.id, EventState.SYNCING, event.attempts + 1, null)
    }

    suspend fun markRetryableFailure(event: CameraEvent, message: String) {
        database.events().updateState(event.id, EventState.READY_TO_SYNC, event.attempts + 1, message.take(240))
    }

    suspend fun markSynced(event: CameraEvent, result: UploadResult) {
        database.events().updateSynced(event.id, event.attempts, result.acknowledgedAt, result.serverEventId)
    }
}
