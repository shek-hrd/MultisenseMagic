package com.multisensemagic.app.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Hardware ambient-light sensor wrapper (TYPE_LIGHT).
 */
class LightSensorSource(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val lightSensor: Sensor? = manager.getDefaultSensor(Sensor.TYPE_LIGHT)
    private var callback: ((lux: Double, timestampNs: Long) -> Unit)? = null

    fun isAvailable(): Boolean = lightSensor != null

    fun describe(): String = lightSensor?.let {
        "${it.name} (${it.vendor}) • max ${"%.0f".format(it.maximumRange)} lx"
    } ?: "No hardware ambient-light sensor found — use Camera estimate fallback."

    fun start(onLux: (lux: Double, timestampNs: Long) -> Unit): Boolean {
        if (lightSensor == null) return false
        callback = onLux
        return manager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        manager.unregisterListener(this)
        callback = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_LIGHT) {
            callback?.invoke(event.values[0].toDouble(), event.timestamp)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
