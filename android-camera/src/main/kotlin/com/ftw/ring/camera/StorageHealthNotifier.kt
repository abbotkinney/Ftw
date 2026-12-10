package com.ftw.ring.camera

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File

object StorageHealthNotifier {
    private const val CHANNEL = "ftw-ring-storage-health"
    private const val NOTIFICATION_ID = 4101
    fun notify(context: Context, policy: RetentionPolicy, events: List<CameraEvent>) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, "FTW Ring storage", NotificationManager.IMPORTANCE_LOW))
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val root = File(context.filesDir, "ftw-ring/events")
        val used = root.listFiles().orEmpty().sumOf { it.length() }
        val quota = policy.quotaMb.toLong() * 1024 * 1024
        val corrupt = events.count { it.state == EventState.CORRUPT }
        val temporary = context.cacheDir.listFiles()?.count { it.name.startsWith("event-") && it.extension == "mp4" } ?: 0
        val warnings = buildList {
            if (used >= quota * 8 / 10) add("storage is ${used * 100 / quota}% full")
            if (corrupt > 0) add("$corrupt event(s) need attention")
            if (temporary > 0) add("$temporary recording(s) await recovery")
        }
        if (warnings.isEmpty()) { manager.cancel(NOTIFICATION_ID); return }
        manager.notify(NOTIFICATION_ID, NotificationCompat.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.stat_notify_error).setContentTitle("FTW Ring local storage").setContentText(warnings.joinToString("; ")).setStyle(NotificationCompat.BigTextStyle().bigText(warnings.joinToString("; "))).setOngoing(false).build())
    }
}
