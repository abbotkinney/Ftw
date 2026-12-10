package com.ftw.ring.camera

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.app.AlertDialog
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class EventDetailActivity : AppCompatActivity() {
    private lateinit var database: CameraDatabase
    private lateinit var clipStore: EncryptedClipStore
    private var event: CameraEvent? = null
    private var thumbnailTemp: File? = null
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        database = CameraDatabase.open(this); clipStore = EncryptedClipStore()
        val eventId = intent.getStringExtra(EXTRA_EVENT_ID)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        val title = TextView(this).apply { text = "Event details"; textSize = 24f }
        val details = TextView(this).apply { textSize = 15f; setPadding(0, 16, 0, 16) }
        val image = ImageView(this).apply { adjustViewBounds = true; minimumHeight = 180 }
        val play = Button(this).apply { text = "Play clip" }
        val delete = Button(this).apply { text = "Delete this local event" }
        root.addView(title); root.addView(details); root.addView(image); root.addView(play); root.addView(delete)
        setContentView(ScrollView(this).apply { addView(root) })
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { eventId?.let { database.events().find(it) } } ?: run { finish(); return@launch }
            event = loaded
            val clip = File(loaded.clipPath)
            details.text = buildString {
                append("ID: ${loaded.id}\n")
                append("Created: ${java.util.Date(loaded.createdAt)}\n")
                append("Duration: ${loaded.durationMs} ms\n")
                append("State: ${loaded.state}\n")
                append("Attempts: ${loaded.attempts}\n")
                if (loaded.acknowledgedAt != null) append("Server acknowledged: ${java.util.Date(loaded.acknowledgedAt)}\n")
                if (!loaded.serverEventId.isNullOrBlank()) append("Server event ID: ${loaded.serverEventId}\n")
                append("Expires: ${java.util.Date(loaded.expiresAt)}\n")
                if (loaded.localMediaDeleted) append("Local media: deleted after successful encrypted upload\n")
                append("Clip integrity: ${if (clip.isFile && EncryptedClipStore.hasEnvelopeHeader(clip)) "valid encrypted envelope" else "missing or invalid"}")
                if (!loaded.lastError.isNullOrBlank()) append("\nLast error: ${loaded.lastError}")
            }
            loaded.thumbnailPath?.let { path ->
                val encrypted = File(path)
                if (encrypted.isFile) {
                    val temp = File(cacheDir, "thumb-${loaded.id}.jpg")
                    withContext(Dispatchers.IO) { clipStore.decryptToTemp(encrypted, temp) }
                    thumbnailTemp = temp
                    image.setImageBitmap(BitmapFactory.decodeFile(temp.absolutePath))
                }
            }
            play.setOnClickListener { playClip(loaded) }
            delete.setOnClickListener { confirmDelete(loaded) }
        }
    }
    private fun playClip(loaded: CameraEvent) {
        lifecycleScope.launch(Dispatchers.IO) {
            val temp = File(cacheDir, "play-${loaded.id}.mp4")
            clipStore.decryptToTemp(File(loaded.clipPath), temp)
            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(this@EventDetailActivity, "$packageName.files", temp)
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }
    }
    private fun confirmDelete(loaded: CameraEvent) {
        AlertDialog.Builder(this).setTitle("Delete local event?").setMessage("This removes the encrypted clip and metadata from this phone. It cannot be undone.").setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
            lifecycleScope.launch(Dispatchers.IO) {
                File(loaded.clipPath).delete(); loaded.thumbnailPath?.let { File(it).delete() }; database.events().delete(loaded.id)
                withContext(Dispatchers.Main) { finish() }
            }
        }.show()
    }
    override fun onDestroy() { thumbnailTemp?.delete(); database.close(); super.onDestroy() }
    companion object { const val EXTRA_EVENT_ID = "event_id" }
}
