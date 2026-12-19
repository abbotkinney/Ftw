package com.ftw.ring.camera

import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class DiagnosticsActivity : AppCompatActivity() {
    private lateinit var database: CameraDatabase
    private lateinit var report: TextView
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        database = CameraDatabase.open(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "Offline diagnostics"; textSize = 24f })
        report = TextView(this).apply { setPadding(0, 24, 0, 24); textSize = 15f }
        root.addView(report)
        root.addView(Button(this).apply { text = "Run reconciliation now"; setOnClickListener { runReconciliation() } })
        root.addView(TextView(this).apply { text = "No network operations are performed by this screen."; setPadding(0, 24, 0, 0) })
        setContentView(ScrollView(this).apply { addView(root) })
        refresh()
    }
    private fun refresh() {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                val events = database.events().all()
                val counts = events.groupingBy { it.state }.eachCount()
                val files = File(filesDir, "ftw-ring/events").listFiles().orEmpty()
                val temporary = cacheDir.listFiles()?.count { it.name.startsWith("event-") && it.extension == "mp4" } ?: 0
                "Events: ${events.size}\n" +
                    "Local pending: ${counts[EventState.LOCAL_PENDING] ?: 0}\n" +
                    "Ready to sync: ${counts[EventState.READY_TO_SYNC] ?: 0}\n" +
                    "Syncing: ${counts[EventState.SYNCING] ?: 0}\n" +
                    "Synced: ${counts[EventState.SYNCED] ?: 0}\n" +
                    "Corrupt: ${counts[EventState.CORRUPT] ?: 0}\n" +
                    "Encrypted storage: ${files.sumOf { it.length() } / 1024} KiB\n" +
                    "Temporary recordings awaiting recovery: $temporary\n\n" +
                    "Node telemetry (local readings)\n" +
                    TelemetryCollector.describe(
                        TelemetryCollector(this@DiagnosticsActivity, DeviceIdentityStore(this@DiagnosticsActivity).deviceId)
                            .read(motion = null, cameraOn = false, recording = false, awarePeer = false,
                                  hubLinked = false, intervalMinutes = 5))
            }
            report.text = text
        }
    }
    private fun runReconciliation() {
        WorkManager.getInstance(this).enqueue(OneTimeWorkRequestBuilder<EventReconciliationWorker>().build())
        Toast.makeText(this, "Reconciliation queued", Toast.LENGTH_SHORT).show()
        report.postDelayed(::refresh, 1500)
    }
    override fun onDestroy() { database.close(); super.onDestroy() }
}
