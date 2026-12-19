package com.ftw.ring.camera

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.StatFs
import android.os.SystemClock
import com.ftw.connectivity.core.TelemetryCodec
import com.ftw.connectivity.core.TelemetryReading

/**
 * Reads this phone's health as a telemetry node. Everything is read locally with no network,
 * no camera frames, no audio and no location. Encoding to a signed T1 frame needs the telemetry
 * key from the join invitation (TelemetryCodec.deriveKey on the transport secret).
 */
class TelemetryCollector(private val context: Context, private val deviceId: String) {
    private var seq = 0

    fun read(motion: MotionEngine?, cameraOn: Boolean, recording: Boolean, awarePeer: Boolean,
             hubLinked: Boolean, intervalMinutes: Int): TelemetryReading {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else null
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val tenthsC = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tempC = if (tenthsC == Int.MIN_VALUE) null else tenthsC / 10

        val free = runCatching {
            val st = StatFs(context.filesDir.absolutePath)
            (st.availableBytes * 100 / st.totalBytes).toInt()
        }.getOrNull()

        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        var status = 0
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) status = status or TelemetryReading.WIFI
        if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) status = status or TelemetryReading.INTERNET
        if (awarePeer) status = status or TelemetryReading.AWARE_PEER
        if (hubLinked) status = status or TelemetryReading.HUB
        if (cameraOn) status = status or TelemetryReading.CAMERA_ON
        if (recording) status = status or TelemetryReading.RECORDING
        if (free != null && free < 10) status = status or TelemetryReading.LOW_STORAGE
        if (motion != null && !motion.enabled) status = status or TelemetryReading.MOTION_PAUSED

        seq = (seq + 1) and 0xFFFF
        return TelemetryReading(
            nodeId = TelemetryCodec.nodeId(deviceId), seq = seq,
            uptimeMinutes = (SystemClock.elapsedRealtime() / 60_000).toInt(),
            batteryPercent = pct, charging = plugged, batteryTempC = tempC,
            motionEvents = motion?.drainMotionCount() ?: 0, brightness = motion?.lastBrightness ?: 0,
            storageFreePercent = free, status = status, intervalMinutes = intervalMinutes,
        )
    }

    companion object {
        fun describe(r: TelemetryReading): String {
            fun on(bit: Int) = if (r.status and bit != 0) "yes" else "no"
            return "Node ${"%08x".format(r.nodeId)} · seq ${r.seq}\n" +
                "Battery: ${r.batteryPercent?.let { "$it%" } ?: "unknown"}${if (r.charging) " (charging)" else ""}\n" +
                "Battery temp: ${r.batteryTempC?.let { "$it °C" } ?: "unknown"}\n" +
                "Uptime: ${r.uptimeMinutes / 60} h ${r.uptimeMinutes % 60} min\n" +
                "Motion events since last report: ${r.motionEvents}\n" +
                "Brightness: ${r.brightness}/255\n" +
                "Free storage: ${r.storageFreePercent?.let { "$it%" } ?: "unknown"}\n" +
                "Wi-Fi: ${on(TelemetryReading.WIFI)} · Internet: ${on(TelemetryReading.INTERNET)} · " +
                "Aware peer: ${on(TelemetryReading.AWARE_PEER)}"
        }
    }
}
