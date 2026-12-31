package com.multisensemagic.app.sensors

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build

data class HardwareSensorInfo(
    val type: Int,
    val typeLabel: String,
    val name: String,
    val vendor: String,
    val maxRange: Float,
    val resolution: Float,
    val maxRateHz: Double,
    val isUncalibrated: Boolean
)

/**
 * Inspects the physical sensors and subsystems present on this device so the UI
 * can show honest hardware limits (especially useful across Samsung Galaxy models).
 */
object DeviceSensorInventory {

    fun listSensors(context: Context): List<HardwareSensorInfo> {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val interestingTypes = listOf(
            Sensor.TYPE_ACCELEROMETER to "Accelerometer",
            Sensor.TYPE_GYROSCOPE to "Gyroscope",
            Sensor.TYPE_MAGNETIC_FIELD to "Magnetometer (Calibrated)",
            Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED to "Magnetometer (Uncalibrated)",
            Sensor.TYPE_LIGHT to "Ambient Light",
            Sensor.TYPE_PRESSURE to "Barometer / Pressure",
            Sensor.TYPE_ROTATION_VECTOR to "Rotation Vector",
            Sensor.TYPE_GRAVITY to "Gravity",
            Sensor.TYPE_LINEAR_ACCELERATION to "Linear Acceleration",
            Sensor.TYPE_PROXIMITY to "Proximity"
        )

        return interestingTypes.mapNotNull { (type, label) ->
            val sensor = manager.getDefaultSensor(type) ?: return@mapNotNull null
            val maxHz = if (sensor.minDelay > 0) 1_000_000.0 / sensor.minDelay.toDouble() else 0.0
            HardwareSensorInfo(
                type = type,
                typeLabel = label,
                name = sensor.name,
                vendor = sensor.vendor,
                maxRange = sensor.maximumRange,
                resolution = sensor.resolution,
                maxRateHz = maxHz,
                isUncalibrated = type == Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED
            )
        }
    }

    fun hasSensor(context: Context, type: Int): Boolean {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        return manager.getDefaultSensor(type) != null
    }

    fun hasMicrophone(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

    fun hasCamera(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ||
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA)

    fun hasGps(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)

    fun deviceSummary(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})"

    fun sensorLimitSummary(context: Context, type: Int, fallbackLabel: String): String {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(type) ?: return fallbackLabel
        val maxHz = if (sensor.minDelay > 0) "%.0f Hz".format(1_000_000.0 / sensor.minDelay) else "event-driven"
        return "${sensor.name} (${sensor.vendor}) • max ~$maxHz • range ±${"%.1f".format(sensor.maximumRange)}"
    }
}
