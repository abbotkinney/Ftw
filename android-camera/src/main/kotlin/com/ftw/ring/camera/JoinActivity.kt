package com.ftw.ring.camera

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class JoinActivity : AppCompatActivity() {
    private var probe: WifiAwareDiscoveryProbe? = null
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
                aware.id -> { probe?.close(); probe = WifiAwareDiscoveryProbe(this) { status.text = "Wi-Fi Aware: $it" }; status.text = "Wi-Fi Aware: checking support, permission, and availability…"; probe!!.startSearch() }
                ble.id -> status.text = "BLE selected. The next step is parent authentication over the local GATT session."
                localWifi.id -> status.text = "Local Wi-Fi selected. Use an authorized local network or parent hotspot; no password bypass is attempted."
                internet.id -> status.text = "Internet selected. FTW will use HTTPS only after an authorized route is available."
            }
        }
        join.setOnClickListener { getPreferences(MODE_PRIVATE).edit().putString("ftw.invitation", invite?.toJson()).putString("ftw.transport", (choices.findViewById<RadioButton>(choices.checkedRadioButtonId)?.tag as? String) ?: "wifi_aware").apply(); Toast.makeText(this, "Invitation saved; parent approval is still required", Toast.LENGTH_LONG).show() }
        setContentView(ScrollView(this).apply { addView(root) })
    }
    override fun onDestroy() { probe?.close(); super.onDestroy() }
}
