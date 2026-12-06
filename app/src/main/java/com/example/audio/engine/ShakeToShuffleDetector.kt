package com.example.audio.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Hardware accelerometer gesture detector for triggering a playlist shuffle event.
 * Uses multi-impulse hysteresis within a bounded time window and post-trigger cooldown
 * to avoid accidental pocket bumps or double-firing.
 */
class ShakeToShuffleDetector(
    context: Context,
    private val timeProviderMs: () -> Long = { System.currentTimeMillis() },
    private val onShakeDetected: () -> Unit
) : SensorEventListener {

    private val sensorManager: SensorManager? =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val accelerometer: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    val isSensorAvailable: Boolean
        get() = accelerometer != null

    @Volatile
    var isListening: Boolean = false
        private set

    @Volatile
    private var sensitivity: ShakeSensitivity = ShakeSensitivity.BALANCED

    private val lock = Any()
    private var firstImpulseMs: Long = 0L
    private var lastImpulseMs: Long = 0L
    private var impulseCount: Int = 0
    private var lastTriggerMs: Long = 0L

    fun setSensitivity(value: ShakeSensitivity) {
        sensitivity = value
    }

    fun start(): Boolean {
        val mgr = sensorManager ?: return false
        val sensor = accelerometer ?: return false
        synchronized(lock) {
            if (isListening) return true
            resetGestureWindowLocked()
            val registered = runCatching {
                mgr.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
            }.getOrDefault(false)
            isListening = registered
            return registered
        }
    }

    fun stop() {
        val mgr = sensorManager ?: return
        synchronized(lock) {
            if (!isListening) return
            runCatching { mgr.unregisterListener(this) }
            isListening = false
            resetGestureWindowLocked()
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        if (event.values.size < 3) return
        if (evaluateAcceleration(event.values[0], event.values[1], event.values[2], timeProviderMs())) {
            onShakeDetected()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No synthetic action required
    }

    /**
     * Evaluates an accelerometer sample (m/s^2 on X, Y, Z) and returns true when a
     * deliberate multi-impulse shake gesture completes outside the cooldown period.
     */
    fun evaluateAcceleration(x: Float, y: Float, z: Float, timestampMs: Long = timeProviderMs()): Boolean {
        if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return false
        val gX = x / SensorManager.GRAVITY_EARTH
        val gY = y / SensorManager.GRAVITY_EARTH
        val gZ = z / SensorManager.GRAVITY_EARTH
        val gForce = sqrt(gX * gX + gY * gY + gZ * gZ)
        val thresholdG = sensitivity.thresholdG

        synchronized(lock) {
            if (timestampMs - lastTriggerMs < COOLDOWN_MS) {
                return false
            }

            if (gForce < thresholdG) {
                if (impulseCount > 0 && timestampMs - firstImpulseMs > GESTURE_WINDOW_MS) {
                    resetGestureWindowLocked()
                }
                return false
            }

            if (impulseCount == 0 || timestampMs - firstImpulseMs > GESTURE_WINDOW_MS) {
                firstImpulseMs = timestampMs
                lastImpulseMs = timestampMs
                impulseCount = 1
                return false
            }

            if (timestampMs - lastImpulseMs >= MIN_IMPULSE_GAP_MS) {
                impulseCount++
                lastImpulseMs = timestampMs
                if (impulseCount >= REQUIRED_IMPULSES) {
                    lastTriggerMs = timestampMs
                    resetGestureWindowLocked()
                    return true
                }
            }
            return false
        }
    }

    private fun resetGestureWindowLocked() {
        firstImpulseMs = 0L
        lastImpulseMs = 0L
        impulseCount = 0
    }

    companion object {
        private const val REQUIRED_IMPULSES = 2
        private const val MIN_IMPULSE_GAP_MS = 70L
        private const val GESTURE_WINDOW_MS = 750L
        private const val COOLDOWN_MS = 1800L
    }
}
