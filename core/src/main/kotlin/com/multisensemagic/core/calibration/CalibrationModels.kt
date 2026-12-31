package com.multisensemagic.core.calibration

import com.multisensemagic.core.dsp.Vec3
import kotlin.math.sqrt

data class VerificationPoint(
    val measured: Double,
    val reference: Double
)

data class ScaleOffsetCalibration(
    val scale: Double = 1.0,
    val offset: Double = 0.0,
    val sampleCount: Int = 0,
    val residualRmse: Double = 0.0
) {
    fun apply(raw: Double): Double = scale * raw + offset
}

data class BiasVec3Calibration(
    val biasX: Double = 0.0,
    val biasY: Double = 0.0,
    val biasZ: Double = 0.0,
    val sampleCount: Int = 0
) {
    fun toVec3(): Vec3 = Vec3(biasX, biasY, biasZ)
}

/**
 * Two-point modal-frequency spring-mass calibration.
 * Eliminates the unknown surface stiffness k and phone effective mass m0 using:
 *   f0 = unloaded phone on soft surface
 *   f1 = phone + known reference mass m_ref
 *   m_x = m_ref * ((f0 / f_x)^2 - 1) / ((f0 / f1)^2 - 1)
 */
data class TwoPointSpringCalibration(
    val baselineHz: Double,
    val referenceMassGrams: Double,
    val referenceHz: Double
) {
    fun isValid(): Boolean =
        baselineHz > 0.0 && referenceHz > 0.0 && referenceHz < baselineHz && referenceMassGrams > 0.0

    fun estimateMassGrams(measuredHz: Double): Double? {
        if (!isValid() || measuredHz <= 0.0 || measuredHz >= baselineHz) return null
        val rRef = baselineHz / referenceHz
        val rMeas = baselineHz / measuredHz
        val denom = rRef * rRef - 1.0
        if (denom <= 1e-6) return null
        val mass = referenceMassGrams * (rMeas * rMeas - 1.0) / denom
        return if (mass.isFinite() && mass >= 0.0) mass else null
    }
}

/**
 * Online Welford variance accumulator so repeated measurements smoothly
 * refine bias estimates and report shrinking standard error.
 */
class RunningStatsRefiner {
    var count: Int = 0
        private set
    var mean: Double = 0.0
        private set
    private var m2: Double = 0.0

    val variance: Double
        get() = if (count > 1) m2 / (count - 1) else 0.0

    val stdDev: Double
        get() = sqrt(variance.coerceAtLeast(0.0))

    val standardError: Double
        get() = if (count > 1) stdDev / sqrt(count.toDouble()) else stdDev

    fun add(value: Double) {
        count++
        val delta = value - mean
        mean += delta / count
        val delta2 = value - mean
        m2 += delta * delta2
    }

    fun reset() {
        count = 0
        mean = 0.0
        m2 = 0.0
    }
}

/**
 * Ordinary least-squares linear calibration fitter for learning improvements
 * across user-supplied reference verification points.
 */
object LinearLeastSquaresFitter {

    fun fit(points: List<VerificationPoint>): ScaleOffsetCalibration? {
        if (points.isEmpty()) return null
        if (points.size == 1) {
            val p = points[0]
            return ScaleOffsetCalibration(
                scale = 1.0,
                offset = p.reference - p.measured,
                sampleCount = 1,
                residualRmse = 0.0
            )
        }

        val n = points.size.toDouble()
        val meanX = points.sumOf { it.measured } / n
        val meanY = points.sumOf { it.reference } / n

        var sXX = 0.0
        var sXY = 0.0
        for (p in points) {
            val dx = p.measured - meanX
            sXX += dx * dx
            sXY += dx * (p.reference - meanY)
        }

        val scale = if (sXX > 1e-9) sXY / sXX else 1.0
        val offset = meanY - scale * meanX

        var sqErr = 0.0
        for (p in points) {
            val err = (scale * p.measured + offset) - p.reference
            sqErr += err * err
        }
        val rmse = sqrt(sqErr / n)

        return ScaleOffsetCalibration(
            scale = scale,
            offset = offset,
            sampleCount = points.size,
            residualRmse = rmse
        )
    }
}
