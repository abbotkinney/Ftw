package com.ftw.ring.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.ftw.connectivity.android.AwareController

class JoinActivity : AppCompatActivity() {
    private var coordinator: AwareSessionCoordinator? = null
    private var invitation: JoinInvitation? = null
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        invitation = intent?.data?.let { JoinInvitation.fromUri(it) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "Join FTW Ring"; textSize = 24f })
        val status = TextView(this).apply { setPadding(0, 16, 0, 16) }
        root.addView(status)
        val choices = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        fun option(label: String, value: String): RadioButton = RadioButton(this).apply { text = label; tag = value; setPadding(0, 8, 0, 8) }
        val aware = option("Wi-Fi Aware — local peer discovery", "wifi_aware")
        val ble = option("Bluetooth LE — local fallback", "ble")
        val localWifi = option("Local Wi-Fi or hotspot", "local_wifi")
        val internet = option("Internet sync when available", "internet")
        choices.addView(aware); choices.addView(ble); choices.addView(localWifi); choices.addView(internet); aware.isChecked = true
        val action = Button(this).apply { text = "Check selected route" }
        val join = Button(this).apply { text = "Save invitation on this phone"; isEnabled = false }
        root.addView(choices); root.addView(action); root.addView(join)
        val invite = invitation
        if (invite == null) status.text = "No invitation was found. Open the complete FTW join link again."
        else if (!invite.verify()) status.text = "Invitation rejected. Its signature is invalid or it has expired."
        else { status.text = "Verified parent: ${invite.parentDeviceId}\nNetwork: ${invite.networkId}\nRole: ${invite.childRole}\nChoose a local route."; join.isEnabled = true }
        action.setOnClickListener {
            when (choices.checkedRadioButtonId) {
                aware.id -> {
                    val permission = if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
                    if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(arrayOf(permission), AWARE_PERMISSION_REQUEST)
                        status.text = "Wi-Fi Aware: grant Nearby Wi-Fi permission, then press Check selected route again."
                    } else if (invite != null && invite.verify()) {
                        coordinator?.close()
                        coordinator = AwareSessionCoordinator(this, invite, AwareController.Role.SUBSCRIBER) { state, peer -> runOnUiThread { status.text = "Wi-Fi Aware: $state${peer?.let { " ($it)" } ?: ""}" } }
                        status.text = "Wi-Fi Aware: starting authenticated search…"
                        coordinator!!.start()
                    }
                }
                ble.id -> status.text = "BLE selected. The next step is parent authentication over the local GATT session."
                localWifi.id -> status.text = "Local Wi-Fi selected. Use an authorized local network or parent hotspot; no password bypass is attempted."
                internet.id -> status.text = "Internet selected. FTW will use HTTPS only after an authorized route is available."
            }
        }
        join.setOnClickListener { getPreferences(MODE_PRIVATE).edit().putString("ftw.invitation", invite?.toJson()).putString("ftw.transport", (choices.findViewById<RadioButton>(choices.checkedRadioButtonId)?.tag as? String) ?: "wifi_aware").apply(); Toast.makeText(this, "Invitation saved; parent approval is still required", Toast.LENGTH_LONG).show() }
        setContentView(ScrollView(this).apply { addView(root) })
    }
    override fun onDestroy() { coordinator?.close(); super.onDestroy() }
    companion object { private const val AWARE_PERMISSION_REQUEST = 9401 }
}
