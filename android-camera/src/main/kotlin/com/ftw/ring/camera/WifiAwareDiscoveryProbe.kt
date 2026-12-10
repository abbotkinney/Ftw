package com.ftw.ring.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.aware.DiscoverySessionCallback
import android.net.wifi.aware.PeerHandle
import android.net.wifi.aware.SubscribeConfig
import android.net.wifi.aware.SubscribeDiscoverySession
import android.net.wifi.aware.WifiAwareManager
import android.net.wifi.aware.WifiAwareSession
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

class WifiAwareDiscoveryProbe(private val context: Context, private val onStatus: (String) -> Unit) {
    private val manager = context.getSystemService(WifiAwareManager::class.java)
    private var awareSession: WifiAwareSession? = null
    private var discovery: SubscribeDiscoverySession? = null

    fun readiness(): List<String> {
        val problems = mutableListOf<String>()
        if (Build.VERSION.SDK_INT < 29 || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE)) problems += "This phone does not report Wi-Fi Aware support"
        val nearby = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        if (ContextCompat.checkSelfPermission(context, nearby) != PackageManager.PERMISSION_GRANTED) problems += "Nearby Wi-Fi permission is not granted"
        if (Build.VERSION.SDK_INT < 33 && context.getSystemService(LocationManager::class.java)?.isLocationEnabled != true) problems += "Location must be enabled for Android Wi-Fi discovery"
        if (manager?.isAvailable != true) problems += "Wi-Fi Aware is currently unavailable"
        return problems
    }

    fun startSearch() {
        val problems = readiness()
        if (problems.isNotEmpty()) { onStatus("Not ready: ${problems.joinToString("; ")}"); return }
        onStatus("Attaching to Wi-Fi Aware…")
        manager?.attach(object : android.net.wifi.aware.AttachCallback() {
            override fun onAttached(session: WifiAwareSession) {
                awareSession = session
                onStatus("Wi-Fi Aware attached; searching for FTW Ring parents…")
                session.subscribe(SubscribeConfig.Builder().setServiceName("ftw-ring-v1").build(), object : DiscoverySessionCallback() {
                    override fun onSubscribeStarted(session: SubscribeDiscoverySession) { discovery = session; onStatus("Searching locally for an authorized FTW parent…") }
                    override fun onServiceDiscovered(peerHandle: PeerHandle, serviceSpecificInfo: ByteArray, matchFilter: MutableList<ByteArray>) { onStatus("FTW parent discovered; invitation authentication is required before connecting") }
                    override fun onServiceLost(peerHandle: PeerHandle, reason: Int) { onStatus("FTW parent left range; continuing local search") }
                    override fun onSessionConfigFailed() { onStatus("Wi-Fi Aware search could not start") }
                    override fun onSessionTerminated() { onStatus("Wi-Fi Aware search ended") }
                }, Handler(Looper.getMainLooper()))
            }
            override fun onAttachFailed() { onStatus("Wi-Fi Aware attach failed; choose BLE or local Wi-Fi") }
            override fun onAwareSessionTerminated() { onStatus("Wi-Fi Aware session ended") }
        }, Handler(Looper.getMainLooper()))
    }

    fun close() { runCatching { discovery?.close() }; runCatching { awareSession?.close() }; discovery = null; awareSession = null }
}
