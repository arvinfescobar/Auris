package com.example.audio.spatial

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.roundToInt

/**
 * Hardware SensorManager listener for relative 3-DOF head tracking using
 * Sensor.TYPE_ROTATION_VECTOR. Never fabricates synthetic motion when no sensor exists.
 */
class HeadTrackingSensorManager(
    context: Context,
    private val onOrientationChanged: (HeadOrientationEuler) -> Unit
) : SensorEventListener {

    private val sensorManager: SensorManager? =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val rotationSensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    val isSensorAvailable: Boolean
        get() = rotationSensor != null

    @Volatile
    var isTrackingActive: Boolean = false
        private set

    private val lock = Any()
    private val currentRotationMatrix = FloatArray(9)
    private var baselineRotationMatrix: FloatArray? = null
    private val angleChangeRad = FloatArray(3)
    private var recenterRequested = false

    @Volatile
    var latestOrientation: HeadOrientationEuler = HeadOrientationEuler()
        private set

    fun start(): Boolean {
        val mgr = sensorManager ?: return false
        val sensor = rotationSensor ?: return false
        synchronized(lock) {
            if (isTrackingActive) return true
            baselineRotationMatrix = null
            recenterRequested = true
            val registered = runCatching {
                mgr.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
            }.getOrDefault(false)
            isTrackingActive = registered
            return registered
        }
    }

    fun stop() {
        val mgr = sensorManager ?: return
        synchronized(lock) {
            if (!isTrackingActive) return
            runCatching { mgr.unregisterListener(this) }
            isTrackingActive = false
            baselineRotationMatrix = null
        }
    }

    fun recenter() {
        synchronized(lock) {
            baselineRotationMatrix = null
            recenterRequested = true
            latestOrientation = HeadOrientationEuler(0f, 0f, 0f)
        }
        onOrientationChanged(HeadOrientationEuler(0f, 0f, 0f))
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        if (event.values.size < 3) return

        val euler: HeadOrientationEuler = synchronized(lock) {
            SensorManager.getRotationMatrixFromVector(currentRotationMatrix, event.values)
            val base = baselineRotationMatrix
            if (base == null || recenterRequested) {
                baselineRotationMatrix = currentRotationMatrix.copyOf()
                recenterRequested = false
                HeadOrientationEuler(0f, 0f, 0f)
            } else {
                SensorManager.getAngleChange(angleChangeRad, currentRotationMatrix, base)
                val yawDeg = normalizeDegrees(-Math.toDegrees(angleChangeRad[0].toDouble()).toFloat())
                val pitchDeg = normalizeDegrees(Math.toDegrees(angleChangeRad[1].toDouble()).toFloat())
                    .coerceIn(-89.0f, 89.0f)
                val rollDeg = normalizeDegrees(Math.toDegrees(angleChangeRad[2].toDouble()).toFloat())
                    .coerceIn(-89.0f, 89.0f)
                HeadOrientationEuler(
                    yawDeg = (yawDeg * 10f).roundToInt() / 10f,
                    pitchDeg = (pitchDeg * 10f).roundToInt() / 10f,
                    rollDeg = (rollDeg * 10f).roundToInt() / 10f
                )
            }
        }
        latestOrientation = euler
        onOrientationChanged(euler)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No synthetic adjustment required
    }

    private fun normalizeDegrees(deg: Float): Float {
        var wrapped = deg % 360f
        if (wrapped > 180f) wrapped -= 360f
        if (wrapped < -180f) wrapped += 360f
        return wrapped
    }
}
