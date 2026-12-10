package com.ftw.ring.camera

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.ftw.connectivity.android.AwareController
import java.util.concurrent.TimeUnit

class ParentInviteActivity : AppCompatActivity() {
    private var invitation: JoinInvitation? = null
    private var coordinator: AwareSessionCoordinator? = null
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val identity = DeviceIdentityStore(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "Invite a phone to FTW Ring"; textSize = 24f })
        root.addView(TextView(this).apply { text = "This invitation is signed by this parent phone and can be opened offline. It expires in 24 hours and does not contain a Wi-Fi password."; setPadding(0, 16, 0, 16) })
        val network = EditText(this).apply { hint = "Network name, for example Venice-local"; setText("venice-local") }
        root.addView(network)
        val output = TextView(this).apply { textSize = 12f; setPadding(0, 18, 0, 18) }
        val create = Button(this).apply { text = "Create signed invitation" }
        val copy = Button(this).apply { text = "Copy invitation link"; isEnabled = false }
        val share = Button(this).apply { text = "Share invitation link"; isEnabled = false }
        root.addView(create); root.addView(output); root.addView(copy); root.addView(share)
        create.setOnClickListener {
            invitation = JoinInvitation.create(identity, network.text.toString().trim().ifBlank { "venice-local" }, System.currentTimeMillis() + TimeUnit.HOURS.toMillis(24))
            val created = invitation!!
            coordinator?.close()
            coordinator = AwareSessionCoordinator(this, created, AwareController.Role.PUBLISHER) { state, peer -> runOnUiThread { output.append("\n\nWi-Fi Aware: $state${peer?.let { " ($it)" } ?: ""}") } }
            val permission = if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
            if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) coordinator!!.start()
            else requestPermissions(arrayOf(permission), AWARE_PERMISSION_REQUEST)
            output.text = "Parent: ${identity.deviceId}\nExpires: ${java.text.DateFormat.getDateTimeInstance().format(created.expiresAt)}\n\n${created.deepLink()}\n\nWi-Fi Aware publisher starting…"
            copy.isEnabled = true; share.isEnabled = true
        }
        copy.setOnClickListener { val link = invitation?.deepLink() ?: return@setOnClickListener; (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("FTW Ring invitation", link)); Toast.makeText(this, "Invitation copied", Toast.LENGTH_SHORT).show() }
        share.setOnClickListener { invitation?.deepLink()?.let { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, it), "Share FTW invitation")) } }
        setContentView(ScrollView(this).apply { addView(root) })
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == AWARE_PERMISSION_REQUEST && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) coordinator?.start()
    }
    override fun onDestroy() { coordinator?.close(); super.onDestroy() }
    companion object { private const val AWARE_PERMISSION_REQUEST = 9402 }
}
