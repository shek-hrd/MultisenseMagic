package com.multisensemagic.app.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle

/**
 * GPS / network location speed wrapper (no Google Play Services dependency).
 */
class LocationSpeedSource(context: Context) : LocationListener {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var callback: ((speedMps: Double, accuracyMps: Double, timestampNs: Long, provider: String) -> Unit)? = null
    private var lastLocation: Location? = null

    fun isGpsEnabled(): Boolean = try {
        manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
    } catch (_: Throwable) {
        false
    }

    @SuppressLint("MissingPermission")
    fun start(
        onSpeed: (speedMps: Double, accuracyMps: Double, timestampNs: Long, provider: String) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        callback = onSpeed
        return try {
            var started = false
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 0f, this)
                started = true
            }
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 0f, this)
                started = true
            }
            if (!started) {
                onError("Enable GPS/Location services, or switch to Camera Reference Speed mode.")
            }
            started
        } catch (t: Throwable) {
            onError("Location error: ${t.message ?: "permission denied"}")
            false
        }
    }

    fun stop() {
        try {
            manager.removeUpdates(this)
        } catch (_: Throwable) {
        }
        callback = null
        lastLocation = null
    }

    override fun onLocationChanged(location: Location) {
        val speedMps = if (location.hasSpeed()) {
            location.speed.toDouble()
        } else {
            val prev = lastLocation
            if (prev != null && location.time > prev.time) {
                prev.distanceTo(location).toDouble() / ((location.time - prev.time) / 1000.0)
            } else {
                0.0
            }
        }
        lastLocation = location

        val speedAcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasSpeedAccuracy()) {
            location.speedAccuracyMetersPerSecond.toDouble()
        } else {
            // Heuristic uncertainty when OS lacks direct speed accuracy
            (location.accuracy.toDouble() * 0.15).coerceIn(0.4, 3.0)
        }

        val ts = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            location.elapsedRealtimeNanos
        } else {
            System.nanoTime()
        }
        callback?.invoke(speedMps, speedAcc, ts, location.provider ?: "gps")
    }

    @Deprecated("Required for API 21-28 compatibility")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit
}
