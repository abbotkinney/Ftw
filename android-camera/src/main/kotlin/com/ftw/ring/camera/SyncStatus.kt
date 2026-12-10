package com.ftw.ring.camera

import android.content.Context

data class SyncStatus(
    val lastSyncAt: Long = 0L,
    val lastAcknowledgedAt: Long = 0L,
    val acknowledgedCount: Int = 0,
    val queueDepth: Int = 0,
    val lastError: String? = null,
    val authFailure: Boolean = false
)

class SyncStatusStore(context: Context) {
    private val preferences = context.getSharedPreferences("ftw-ring-sync-status", Context.MODE_PRIVATE)
    fun read() = SyncStatus(
        preferences.getLong(KEY_LAST_SYNC, 0L), preferences.getLong(KEY_LAST_ACK, 0L), preferences.getInt(KEY_COUNT, 0),
        preferences.getInt(KEY_QUEUE, 0), preferences.getString(KEY_ERROR, null), preferences.getBoolean(KEY_AUTH, false)
    )
    fun update(status: SyncStatus) = preferences.edit()
        .putLong(KEY_LAST_SYNC, status.lastSyncAt).putLong(KEY_LAST_ACK, status.lastAcknowledgedAt)
        .putInt(KEY_COUNT, status.acknowledgedCount).putInt(KEY_QUEUE, status.queueDepth)
        .putString(KEY_ERROR, status.lastError).putBoolean(KEY_AUTH, status.authFailure).apply()
    companion object {
        private const val KEY_LAST_SYNC = "last_sync_at"; private const val KEY_LAST_ACK = "last_acknowledged_at"; private const val KEY_COUNT = "acknowledged_count"
        private const val KEY_QUEUE = "queue_depth"; private const val KEY_ERROR = "last_error"; private const val KEY_AUTH = "auth_failure"
    }
}
