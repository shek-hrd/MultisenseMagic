package com.multisensemagic.core.dsp

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

data class Vec3(val x: Double, val y: Double, val z: Double) {
    fun magnitude(): Double = sqrt(x * x + y * y + z * z)
    operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scalar: Double): Vec3 = Vec3(x * scalar, y * scalar, z * scalar)
}

/**
 * Pure-Kotlin basic signal statistics and geometry helpers.
 */
object SignalMath {

    fun mean(values: DoubleArray): Double {
        if (values.isEmpty()) return 0.0
        var sum = 0.0
        for (v in values) sum += v
        return sum / values.size
    }

    fun variance(values: DoubleArray): Double {
        if (values.isEmpty()) return 0.0
        val m = mean(values)
        var acc = 0.0
        for (v in values) {
            val d = v - m
            acc += d * d
        }
        return acc / values.size
    }

    fun stdDev(values: DoubleArray): Double = sqrt(variance(values))

    fun rms(values: DoubleArray): Double {
        if (values.isEmpty()) return 0.0
        var acc = 0.0
        for (v in values) acc += v * v
        return sqrt(acc / values.size)
    }

    fun median(values: DoubleArray): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.copyOf().also { it.sort() }
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid]
        }
    }

    fun meanVec3(samples: List<Vec3>): Vec3 {
        if (samples.isEmpty()) return Vec3(0.0, 0.0, 0.0)
        var sx = 0.0
        var sy = 0.0
        var sz = 0.0
        for (v in samples) {
            sx += v.x
            sy += v.y
            sz += v.z
        }
        val n = samples.size.toDouble()
        return Vec3(sx / n, sy / n, sz / n)
    }

    fun lowPassFilter(prev: Vec3, current: Vec3, alpha: Double): Vec3 {
        val a = alpha.coerceIn(0.0, 1.0)
        return Vec3(
            x = a * prev.x + (1.0 - a) * current.x,
            y = a * prev.y + (1.0 - a) * current.y,
            z = a * prev.z + (1.0 - a) * current.z
        )
    }

    /** Pitch angle (degrees) relative to flat horizontal XY plane. */
    fun pitchDegrees(gravity: Vec3): Double {
        val denom = sqrt(gravity.x * gravity.x + gravity.z * gravity.z)
        return atan2(gravity.y, denom) * (180.0 / PI)
    }

    /** Roll angle (degrees) relative to flat horizontal XY plane. */
    fun rollDegrees(gravity: Vec3): Double {
        return atan2(-gravity.x, gravity.z) * (180.0 / PI)
    }

    /** Total inclination angle (degrees) between device Z axis and vertical. */
    fun totalTiltDegrees(gravity: Vec3): Double {
        val mag = gravity.magnitude()
        if (mag < 1e-9) return 0.0
        val horiz = sqrt(gravity.x * gravity.x + gravity.y * gravity.y)
        return atan2(horiz, kotlin.math.abs(gravity.z)) * (180.0 / PI)
    }

    /** Estimates actual sample rate (Hz) and normalized jitter from nanosecond timestamps. */
    fun sampleTimingStats(timestampsNs: List<Long>): Pair<Double, Double> {
        if (timestampsNs.size < 2) return 0.0 to 0.0
        val intervals = DoubleArray(timestampsNs.size - 1)
        var valid = 0
        for (i in 1 until timestampsNs.size) {
            val dt = (timestampsNs[i] - timestampsNs[i - 1]) / 1_000_000_000.0
            if (dt > 1e-6 && dt < 10.0) {
                intervals[valid++] = dt
            }
        }
        if (valid == 0) return 0.0 to 0.0
        val trimmed = intervals.copyOf(valid)
        val meanDt = mean(trimmed)
        if (meanDt <= 0.0) return 0.0 to 0.0
        val jitter = (stdDev(trimmed) / meanDt).coerceAtLeast(0.0)
        return (1.0 / meanDt) to jitter
    }
}
