package com.ftw.ring.camera

import android.content.Context

data class RetentionPolicy(
    val retentionDays: Int = 7,
    val quotaMb: Int = 512,
    val uploadMedia: Boolean = false,
    val serverRetentionDays: Int = 7,
    val deleteLocalAfterMediaUpload: Boolean = false
)

class RetentionPolicyStore(context: Context) {
    private val preferences = context.getSharedPreferences("ftw-ring-retention", Context.MODE_PRIVATE)
    fun read(): RetentionPolicy = RetentionPolicy(
        retentionDays = preferences.getInt(KEY_DAYS, 7).coerceIn(1, 30),
        quotaMb = preferences.getInt(KEY_QUOTA_MB, 512).coerceIn(64, 4096),
        uploadMedia = preferences.getBoolean(KEY_UPLOAD_MEDIA, false),
        serverRetentionDays = preferences.getInt(KEY_SERVER_DAYS, 7).coerceIn(1, 30),
        deleteLocalAfterMediaUpload = preferences.getBoolean(KEY_DELETE_LOCAL, false)
    )
    fun write(policy: RetentionPolicy) {
        preferences.edit().putInt(KEY_DAYS, policy.retentionDays.coerceIn(1, 30)).putInt(KEY_QUOTA_MB, policy.quotaMb.coerceIn(64, 4096))
            .putBoolean(KEY_UPLOAD_MEDIA, policy.uploadMedia).putInt(KEY_SERVER_DAYS, policy.serverRetentionDays.coerceIn(1, 30))
            .putBoolean(KEY_DELETE_LOCAL, policy.deleteLocalAfterMediaUpload).apply()
    }
    companion object {
        private const val KEY_DAYS = "retention_days"; private const val KEY_QUOTA_MB = "quota_mb"; private const val KEY_UPLOAD_MEDIA = "upload_media"
        private const val KEY_SERVER_DAYS = "server_retention_days"; private const val KEY_DELETE_LOCAL = "delete_local_after_media_upload"
    }
}
