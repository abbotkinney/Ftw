package com.ftw.ring.camera

import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import java.io.File

class OfflineGalleryActivity : AppCompatActivity() {
    private lateinit var db: CameraDatabase
    private lateinit var clipStore: EncryptedClipStore
    override fun onCreate(state: Bundle?) {
        super.onCreate(state); db = CameraDatabase.open(this); clipStore = EncryptedClipStore()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 20, 20, 20) }
        list.addView(TextView(this).apply { text = "Offline encrypted clips"; textSize = 22f })
        setContentView(ScrollView(this).apply { addView(list) })
        lifecycleScope.launch {
            // A production timeline will collect the Flow; this activity uses an explicit one-shot query below.
            val query = withContext(Dispatchers.IO) { db.events().findAllOnce() }
            query.forEach { event ->
                list.addView(Button(this@OfflineGalleryActivity).apply {
                    text = buildString {
                        append("${event.kind} • ${java.util.Date(event.createdAt)}\n")
                        append("${event.state} • attempts=${event.attempts}")
                        if (!event.lastError.isNullOrBlank()) append("\n${event.lastError}")
                    }
                    setOnClickListener { startActivity(Intent(this@OfflineGalleryActivity, EventDetailActivity::class.java).putExtra(EventDetailActivity.EXTRA_EVENT_ID, event.id)) }
                })
            }
        }
    }
    override fun onDestroy() { db.close(); super.onDestroy() }
}

private suspend fun CameraEventDao.findAllOnce(): List<CameraEvent> = observeAll().first()
