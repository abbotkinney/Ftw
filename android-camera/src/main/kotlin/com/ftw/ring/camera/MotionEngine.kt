package com.ftw.ring.camera

import androidx.camera.core.ImageProxy
import kotlin.math.abs

class MotionEngine(private var sensitivity: Float = 0.35f) {
    private var previous: IntArray? = null
    private var frameNumber = 0L
    var enabled: Boolean = true
    /** Telemetry: motion detections since the last drain, and the last average brightness (0..255). */
    @Volatile var lastBrightness: Int = 0; private set
    private val motionCount = java.util.concurrent.atomic.AtomicInteger(0)
    fun drainMotionCount(): Int = motionCount.getAndSet(0)
    fun setSensitivity(value: Int) { sensitivity = (value.coerceIn(1, 100) / 100f) }
    fun analyze(image: ImageProxy): Boolean {
        if (!enabled) { image.close(); return false }
        // Five samples per second at most; CameraX may provide more frames.
        if (++frameNumber % 3L != 0L) { image.close(); return false }
        val plane = image.planes.firstOrNull() ?: run { image.close(); return false }
        val buffer = plane.buffer
        val sampleCount = 320 * 240
        val current = IntArray(sampleCount)
        val stride = (buffer.remaining() / sampleCount).coerceAtLeast(1)
        var i = 0
        while (i < sampleCount && buffer.hasRemaining()) { current[i] = buffer.get().toInt() and 0xFF; repeat(stride - 1) { if (buffer.hasRemaining()) buffer.get() }; i++ }
        val old = previous; previous = current; image.close()
        if (old == null || i == 0) return false
        var changed = 0; var energy = 0L
        for (n in 0 until minOf(i, old.size)) { val delta = abs(current[n] - old[n]); if (delta > 18) changed++; energy += delta }
        val changedRatio = changed.toFloat() / i
        val averageDelta = energy.toFloat() / i
        var sum = 0L; for (n in 0 until i) sum += current[n]; lastBrightness = (sum / i).toInt()
        val moved = changedRatio >= (0.015f + (1f - sensitivity) * 0.08f) && averageDelta >= 3.0f
        if (moved) motionCount.incrementAndGet()
        return moved
    }
}
