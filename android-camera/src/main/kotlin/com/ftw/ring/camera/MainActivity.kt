package com.ftw.ring.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.ftw.ring.camera.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var database: CameraDatabase
    private lateinit var storage: LocalStorageEngine
    private lateinit var clipStore: EncryptedClipStore
    private lateinit var motion: MotionEngine
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var startedAt = 0L
    private var motionEnabled = true
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) bindCamera() else showError("Camera permission is required for local capture") }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        binding = ActivityMainBinding.inflate(layoutInflater); setContentView(binding.root)
        cameraExecutor = Executors.newSingleThreadExecutor()
        database = CameraDatabase.open(this); storage = LocalStorageEngine(this, database); clipStore = EncryptedClipStore(); motion = MotionEngine()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("ftw-ring-storage-maintenance", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<StorageMaintenanceWorker>(1, TimeUnit.DAYS).build())
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("ftw-ring-event-reconciliation", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<EventReconciliationWorker>(6, TimeUnit.HOURS).build())
        binding.sensitivity.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: android.widget.SeekBar?, value: Int, fromUser: Boolean) { motion.setSensitivity(value.coerceAtLeast(1)) }
            override fun onStartTrackingTouch(bar: android.widget.SeekBar?) = Unit
            override fun onStopTrackingTouch(bar: android.widget.SeekBar?) = Unit
        })
        binding.motionButton.setOnClickListener { motionEnabled = !motionEnabled; motion.enabled = motionEnabled; binding.motionButton.text = if (motionEnabled) "Motion: ON" else "Motion: OFF"; binding.statusText.text = if (motionEnabled) "Local motion analysis active" else "Motion detection paused" }
        binding.galleryButton.setOnClickListener { openLatestClip() }
        binding.diagnosticsButton.setOnClickListener { startActivity(Intent(this, DiagnosticsActivity::class.java)) }
        binding.retentionButton.setOnClickListener { startActivity(Intent(this, RetentionPolicyActivity::class.java)) }
        binding.syncButton.setOnClickListener { startActivity(Intent(this, SyncAuthorizationActivity::class.java)) }
        binding.enrollmentButton.setOnClickListener { startActivity(Intent(this, EnrollmentActivity::class.java)) }
        binding.inviteButton.setOnClickListener { startActivity(Intent(this, ParentInviteActivity::class.java)) }
        binding.joinButton.setOnClickListener { startActivity(Intent(this, JoinActivity::class.java)) }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) bindCamera() else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun bindCamera() {
        ProcessCameraProvider.getInstance(this).addListener({
            val provider = ProcessCameraProvider.getInstance(this).get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = binding.preview.surfaceProvider }
            val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()
            videoCapture = VideoCapture.withOutput(recorder)
            val analysis = ImageAnalysis.Builder().setTargetResolution(android.util.Size(320, 240)).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(cameraExecutor) { image -> if (motion.analyze(image)) runOnUiThread { onMotion() } }
            try { provider.unbindAll(); provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, videoCapture, analysis); binding.statusText.text = "Camera ready — local only" }
            catch (error: Exception) { showError("Camera unavailable: ${error.javaClass.simpleName}") }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun onMotion() {
        if (!motionEnabled || activeRecording != null) return
        binding.statusText.text = "Motion detected — recording locally"; binding.recordingIndicator.setBackgroundColor(0xFFE53935.toInt())
        val output = File(cacheDir, "event-${System.currentTimeMillis()}.mp4")
        val capture = videoCapture ?: return
        val options = FileOutputOptions.Builder(output).build()
        activeRecording = capture.output.prepareRecording(this, options).start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> { startedAt = SystemClock.elapsedRealtime(); binding.statusText.text = "Recording event" }
                is VideoRecordEvent.Finalize -> finishRecording(output, event)
            }
        }
        lifecycleScope.launch { kotlinx.coroutines.delay(30_000); activeRecording?.stop() }
    }

    private fun finishRecording(temp: File, event: VideoRecordEvent.Finalize) {
        activeRecording = null; binding.recordingIndicator.setBackgroundColor(0xFF777777.toInt())
        if (event.error != VideoRecordEvent.Finalize.ERROR_NONE || !temp.exists()) { temp.delete(); showError("Recording failed; no event was saved"); return }
        val id = "motion-${System.currentTimeMillis()}"
        lifecycleScope.launch(Dispatchers.IO) {
            val encrypted = File(storage.root, "$id.ftwclip")
            var thumbnail: File? = null
            try {
                thumbnail = createThumbnail(temp, id)
                clipStore.encrypt(temp, encrypted)
                temp.delete()
                val encryptedThumbnail = thumbnail?.let { source -> File(storage.root, "$id.thumb.ftwclip").also { target -> clipStore.encrypt(source, target); source.delete() } }
                val policy = RetentionPolicyStore(this@MainActivity).read()
                database.events().insert(CameraEvent(id, clipPath = encrypted.absolutePath, thumbnailPath = encryptedThumbnail?.absolutePath, durationMs = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0), expiresAt = System.currentTimeMillis() + policy.retentionDays.toLong() * 24 * 60 * 60 * 1000))
                storage.retainWithinQuota(policy.quotaMb.toLong() * 1024 * 1024, policy.retentionDays)
                withContext(Dispatchers.Main) { binding.statusText.text = "Saved encrypted clip offline" }
            } catch (error: Exception) { encrypted.delete(); thumbnail?.delete(); withContext(Dispatchers.Main) { showError("Could not protect clip locally; source retained for recovery") } }
        }
    }

    private fun createThumbnail(source: File, id: String): File? = try {
        val retriever = android.media.MediaMetadataRetriever()
        retriever.setDataSource(source.absolutePath)
        val bitmap = retriever.getFrameAtTime(0)
        retriever.release()
        bitmap?.let { image -> File(cacheDir, "$id.jpg").also { file -> file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }; image.recycle() } }
    } catch (_: Exception) { null }

    private fun openLatestClip() {
        startActivity(Intent(this, OfflineGalleryActivity::class.java))
    }
    private fun showError(message: String) { binding.statusText.text = message; Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
    override fun onDestroy() { activeRecording?.stop(); cameraExecutor.shutdown(); database.close(); super.onDestroy() }
}
