package com.ftw.ring.camera

import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

class RetentionPolicyActivity : AppCompatActivity() {
    private lateinit var store: RetentionPolicyStore
    override fun onCreate(state: Bundle?) {
        super.onCreate(state); store = RetentionPolicyStore(this)
        val current = store.read()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "Retention and media policy"; textSize = 24f })
        root.addView(TextView(this).apply { text = "Local cleanup is independent from server media retention. Media upload is disabled by default. Uploads contain the phone’s existing encrypted clip and thumbnail envelopes; FTW Ring cannot decrypt them on the server."; setPadding(0, 16, 0, 16) })
        val days = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; hint = "Local retention days (1–30)"; setText(current.retentionDays.toString()) }
        val quota = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; hint = "Local storage quota MB (64–4096)"; setText(current.quotaMb.toString()) }
        val uploadMedia = CheckBox(this).apply { text = "Upload encrypted videos and thumbnails when metadata is acknowledged"; isChecked = current.uploadMedia }
        val serverDays = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; hint = "Server media retention days (1–30)"; setText(current.serverRetentionDays.toString()) }
        val deleteLocal = CheckBox(this).apply { text = "Delete local encrypted media only after all enabled media uploads succeed"; isChecked = current.deleteLocalAfterMediaUpload }
        val save = Button(this).apply { text = "Save policy and run cleanup" }
        root.addView(days); root.addView(quota); root.addView(uploadMedia); root.addView(serverDays); root.addView(deleteLocal); root.addView(save)
        root.addView(TextView(this).apply { text = "Safe defaults: 7 local days, 512 MB, media upload off, server retention 7 days, and local deletion off. Server expiry does not delete anything from this phone."; setPadding(0, 24, 0, 0) })
        setContentView(ScrollView(this).apply { addView(root) })
        save.setOnClickListener {
            val parsedDays = days.text.toString().toIntOrNull(); val parsedQuota = quota.text.toString().toIntOrNull(); val parsedServerDays = serverDays.text.toString().toIntOrNull()
            if (parsedDays == null || parsedQuota == null || parsedServerDays == null || parsedDays !in 1..30 || parsedQuota !in 64..4096 || parsedServerDays !in 1..30) {
                Toast.makeText(this, "Enter local/server days 1–30 and quota 64–4096 MB", Toast.LENGTH_LONG).show(); return@setOnClickListener
            }
            if (deleteLocal.isChecked && !uploadMedia.isChecked) { Toast.makeText(this, "Enable encrypted media upload before enabling local deletion", Toast.LENGTH_LONG).show(); return@setOnClickListener }
            store.write(RetentionPolicy(parsedDays, parsedQuota, uploadMedia.isChecked, parsedServerDays, deleteLocal.isChecked))
            WorkManager.getInstance(this).enqueue(OneTimeWorkRequestBuilder<StorageMaintenanceWorker>().build())
            Toast.makeText(this, "Policy saved; cleanup queued", Toast.LENGTH_SHORT).show(); finish()
        }
    }
}
