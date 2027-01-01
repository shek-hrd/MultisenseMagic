package com.multisensemagic.app.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Raw accelerometer + optional gyroscope + optional rotation vector stream.
 */
class MotionSensorSource(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel: Sensor? = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyro: Sensor? = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private var onAccel: ((Double, Double, Double, Long) -> Unit)? = null
    private var onGyro: ((Double, Double, Double, Long) -> Unit)? = null

    fun isAvailable(): Boolean = accel != null
    fun hasGyro(): Boolean = gyro != null

    fun describe(): String {
        val a = accel?.let { "${it.name} (${it.vendor})" } ?: "Unavailable"
        val g = gyro?.let { " + ${it.name}" } ?: " (no gyroscope)"
        return "$a$g"
    }

    fun start(
        fastest: Boolean = false,
        onAccelSample: (x: Double, y: Double, z: Double, timestampNs: Long) -> Unit,
        onGyroSample: ((x: Double, y: Double, z: Double, timestampNs: Long) -> Unit)? = null
    ): Boolean {
        if (accel == null) return false
        onAccel = onAccelSample
        onGyro = onGyroSample
        val delay = if (fastest) SensorManager.SENSOR_DELAY_FASTEST else SensorManager.SENSOR_DELAY_GAME
        val ok = manager.registerListener(this, accel, delay)
        gyro?.let { manager.registerListener(this, it, delay) }
        return ok
    }

    fun stop() {
        manager.unregisterListener(this)
        onAccel = null
        onGyro = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                onAccel?.invoke(
                    event.values[0].toDouble(),
                    event.values[1].toDouble(),
                    event.values[2].toDouble(),
                    event.timestamp
                )
            }
            Sensor.TYPE_GYROSCOPE -> {
                onGyro?.invoke(
                    event.values[0].toDouble(),
                    event.values[1].toDouble(),
                    event.values[2].toDouble(),
                    event.timestamp
                )
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
