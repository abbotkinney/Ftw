package com.ftw.ring.camera

import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.net.URI
import java.util.Date
import java.util.concurrent.TimeUnit

class SyncAuthorizationActivity : AppCompatActivity() {
    private lateinit var store: SyncAuthorizationStore
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = SyncAuthorizationStore(this)
        val current = store.read()
        val tokenStore = SecureTokenStore(this)
        val status = SyncStatusStore(this).read()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "Authorized synchronization"; textSize = 24f })
        root.addView(TextView(this).apply { text = "Synchronization is disabled by default. Enabling it authorizes only the HTTPS endpoint you enter. This feature uploads signed metadata only; encrypted video and thumbnails remain on this phone."; setPadding(0, 16, 0, 16) })
        val statusText = TextView(this).apply { text = formatStatus(tokenStore, status); setPadding(0, 0, 0, 16) }
        val enabled = CheckBox(this).apply { text = "I authorize FTW Ring to synchronize with this endpoint"; isChecked = current.optedIn }
        val endpoint = EditText(this).apply { hint = "https://example.invalid/ftw"; setText(current.endpoint); inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI }
        val token = EditText(this).apply { hint = "Short-lived bearer token from backend activation or rotation"; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val save = Button(this).apply { text = "Save synchronization policy" }
        root.addView(statusText); root.addView(enabled); root.addView(endpoint); root.addView(token); root.addView(save)
        setContentView(ScrollView(this).apply { addView(root) })
        save.setOnClickListener {
            val value = endpoint.text.toString().trim()
            if (enabled.isChecked && !isHttps(value)) { Toast.makeText(this, "Opted-in synchronization requires an https:// endpoint", Toast.LENGTH_LONG).show(); return@setOnClickListener }
            val suppliedToken = token.text.toString().trim()
            if (enabled.isChecked && suppliedToken.isBlank() && tokenStore.read().isNullOrBlank()) { Toast.makeText(this, "Paste the short-lived backend token before enabling sync", Toast.LENGTH_LONG).show(); return@setOnClickListener }
            store.write(SyncAuthorization(enabled.isChecked, value))
            if (suppliedToken.isNotBlank()) tokenStore.save(suppliedToken)
            if (enabled.isChecked) WorkManager.getInstance(this).enqueueUniquePeriodicWork("ftw-ring-authorized-sync", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<AuthorizedSyncWorker>(15, TimeUnit.MINUTES).build()) else { WorkManager.getInstance(this).cancelUniqueWork("ftw-ring-authorized-sync"); tokenStore.clear() }
            Toast.makeText(this, if (enabled.isChecked) "Authorization saved; sync worker enabled" else "Synchronization disabled", Toast.LENGTH_SHORT).show(); finish()
        }
    }
    private fun formatStatus(tokens: SecureTokenStore, status: SyncStatus): String = buildString {
        append("Token: ")
        append(if (tokens.read().isNullOrBlank()) "not configured" else if (tokens.isExpired()) "EXPIRED" else "configured")
        val expiry = tokens.expiresAt()
        if (expiry > 0) append(" (expires ${Date(expiry)})") else if (!tokens.read().isNullOrBlank()) append(" (expiry unknown; replace it to record expiry)")
        append("\nQueue depth: ${status.queueDepth}; acknowledgments this install: ${status.acknowledgedCount}")
        if (status.lastAcknowledgedAt > 0) append("\nLast server acknowledgment: ${Date(status.lastAcknowledgedAt)}")
        if (status.lastSyncAt > 0) append("\nLast sync attempt: ${Date(status.lastSyncAt)}")
        if (!status.lastError.isNullOrBlank()) append("\nLast sync status: ${status.lastError}")
    }
    private fun isHttps(value: String): Boolean = try { URI(value).scheme.equals("https", true) && !URI(value).host.isNullOrBlank() } catch (_: Exception) { false }
}
