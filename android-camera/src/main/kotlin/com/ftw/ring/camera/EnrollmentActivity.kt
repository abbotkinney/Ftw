package com.ftw.ring.camera

import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class EnrollmentActivity : AppCompatActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val identity = DeviceIdentityStore(this)
        val request = identity.enrollmentRequest()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "Device enrollment"; textSize = 24f })
        root.addView(TextView(this).apply { text = "This creates a public enrollment request. The private signing key stays in Android Keystore. Do not paste enrollment requests into untrusted services."; setPadding(0, 16, 0, 16) })
        root.addView(TextView(this).apply { text = "Device ID\n${identity.deviceId}\n\nPublic-key fingerprint\n${identity.fingerprint()}" })
        val copy = Button(this).apply { text = "Copy public enrollment request" }
        val share = Button(this).apply { text = "Share enrollment request" }
        root.addView(copy); root.addView(share)
        setContentView(ScrollView(this).apply { addView(root) })
        copy.setOnClickListener { (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("FTW Ring enrollment", request)); Toast.makeText(this, "Public request copied", Toast.LENGTH_SHORT).show() }
        share.setOnClickListener { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_TEXT, request), "Share enrollment request")) }
    }
}
