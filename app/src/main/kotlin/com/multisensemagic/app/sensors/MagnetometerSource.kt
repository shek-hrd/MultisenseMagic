package com.multisensemagic.app.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Prefers TYPE_MAGNETIC_FIELD_UNCALIBRATED so raw deltas are not masked by OS hard-iron drift compensation,
 * falling back to TYPE_MAGNETIC_FIELD on older devices.
 */
class MagnetometerSource(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val uncal: Sensor? = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED)
    private val cal: Sensor? = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val active: Sensor? = uncal ?: cal

    val isUsingUncalibrated: Boolean = uncal != null
    val maxRangeMicroTesla: Double = active?.maximumRange?.toDouble() ?: 0.0

    private var callback: ((Double, Double, Double, Long, Boolean) -> Unit)? = null

    fun isAvailable(): Boolean = active != null

    fun describe(): String {
        val s = active ?: return "No magnetometer available on this device."
        val mode = if (isUsingUncalibrated) "Uncalibrated raw" else "Calibrated"
        val maxHz = if (s.minDelay > 0) "%.0f Hz".format(1_000_000.0 / s.minDelay) else "unknown Hz"
        return "${s.name} ($mode, max ~$maxHz, range ±${"%.0f".format(s.maximumRange)} µT)"
    }

    fun start(
        onSample: (x: Double, y: Double, z: Double, timestampNs: Long, isUncalibrated: Boolean) -> Unit
    ): Boolean {
        val sensor = active ?: return false
        callback = onSample
        return manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        manager.unregisterListener(this)
        callback = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        callback?.invoke(
            event.values[0].toDouble(),
            event.values[1].toDouble(),
            event.values[2].toDouble(),
            event.timestamp,
            isUsingUncalibrated
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
