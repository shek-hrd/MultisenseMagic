package com.multisensemagic.core.measurements

import com.multisensemagic.core.calibration.BiasVec3Calibration
import com.multisensemagic.core.calibration.CalibrationStore
import com.multisensemagic.core.dsp.SignalMath
import com.multisensemagic.core.dsp.Vec3
import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.MeasurementResult
import com.multisensemagic.core.model.SampleQuality
import com.multisensemagic.core.model.SecondaryMetric
import com.multisensemagic.core.uncertainty.UncertaintyEngine
import com.multisensemagic.core.uncertainty.UncertaintyInput
import kotlin.math.abs

/**
 * Separates gravity and dynamic linear acceleration, removes zero bias, and
 * computes calibrated tilt angles.
 */
class TiltAccelProcessor(
    private val store: CalibrationStore,
    private val storageKey: String = MeasurementIds.TILT_ACCEL
) {
    private val recentSamples = ArrayDeque<Vec3>()
    private val recentTimestamps = ArrayDeque<Long>()
    private val maxWindow = 60

    private var gravityEstimate: Vec3 = Vec3(0.0, 0.0, 9.81)
    private var lastLinearAccel: Vec3 = Vec3(0.0, 0.0, 0.0)
    private var lastPitchDeg: Double = 0.0
    private var lastRollDeg: Double = 0.0
    private var lastTiltDeg: Double = 0.0

    private var bias: BiasVec3Calibration? = store.loadBiasVec3(storageKey)

    fun isCalibrated(): Boolean = bias != null

    fun addSample(raw: Vec3, timestampNs: Long) {
        if (recentSamples.size >= maxWindow) {
            recentSamples.removeFirst()
            recentTimestamps.removeFirst()
        }
        recentSamples.addLast(raw)
        recentTimestamps.addLast(timestampNs)

        val biasVec = bias?.toVec3() ?: Vec3(0.0, 0.0, 0.0)
        val corrected = raw - biasVec
        gravityEstimate = SignalMath.lowPassFilter(gravityEstimate, corrected, alpha = 0.8)
        lastLinearAccel = corrected - gravityEstimate
        lastPitchDeg = SignalMath.pitchDegrees(gravityEstimate)
        lastRollDeg = SignalMath.rollDegrees(gravityEstimate)
        lastTiltDeg = SignalMath.totalTiltDegrees(gravityEstimate)
    }

    /** Captures X/Y zero-offset while the phone rests flat screen-up on a level surface. */
    fun calibrateZero(): Boolean {
        if (recentSamples.size < 5) return false
        val avg = SignalMath.meanVec3(recentSamples.toList())
        // Preserve gravitational Z reference so screen-up stays ~+9.81 m/s^2
        val zBias = avg.z - if (avg.z >= 0.0) 9.80665 else -9.80665
        val newBias = BiasVec3Calibration(
            biasX = avg.x,
            biasY = avg.y,
            biasZ = zBias,
            sampleCount = recentSamples.size
        )
        bias = newBias
        store.saveBiasVec3(storageKey, newBias)

        // Reset filter cleanly around the newly calibrated flat vector
        gravityEstimate = avg - newBias.toVec3()
        lastLinearAccel = Vec3(0.0, 0.0, 0.0)
        lastPitchDeg = SignalMath.pitchDegrees(gravityEstimate)
        lastRollDeg = SignalMath.rollDegrees(gravityEstimate)
        lastTiltDeg = SignalMath.totalTiltDegrees(gravityEstimate)
        return true
    }

    fun clearCalibration() {
        bias = null
        store.clear(storageKey)
    }

    fun lastPitch(): Double = lastPitchDeg
    fun lastRoll(): Double = lastRollDeg

    fun processCurrent(): MeasurementResult {
        val (hz, jitter) = SignalMath.sampleTimingStats(recentTimestamps.toList())
        val mags = DoubleArray(recentSamples.size) { i ->
            val v = recentSamples.elementAt(i) - (bias?.toVec3() ?: Vec3(0.0, 0.0, 0.0))
            v.magnitude()
        }
        val spread = if (mags.size > 2) SignalMath.stdDev(mags) else 0.0
        val saturated = recentSamples.any { abs(it.x) > 19.0 || abs(it.y) > 19.0 || abs(it.z) > 19.0 }

        val quality = SampleQuality(
            sampleRateHz = hz,
            targetRateHz = 50.0,
            jitterFraction = jitter,
            sampleCount = recentSamples.size,
            stabilityStdDev = spread * 2.0,
            isSaturated = saturated
        )

        val confidence = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.RELIABLE,
                isCalibrated = bias != null,
                sampleQuality = quality,
                unit = "°",
                baseUncertainty = 0.35
            )
        )

        return MeasurementResult(
            measurementId = MeasurementIds.TILT_ACCEL,
            title = "Tilt, Orientation & Acceleration",
            tier = EvidenceTier.RELIABLE,
            activeMethod = "Accelerometer gravity vector + low-pass separation",
            value = lastTiltDeg,
            formattedValue = "${"%.1f".format(lastTiltDeg)}°",
            unit = "°",
            sampleQuality = quality,
            confidence = confidence,
            secondaryMetrics = listOf(
                SecondaryMetric("Pitch", "${"%+.1f".format(lastPitchDeg)}°"),
                SecondaryMetric("Roll", "${"%+.1f".format(lastRollDeg)}°"),
                SecondaryMetric("Total |a|", "${"%.2f".format(gravityEstimate.magnitude())} m/s²"),
                SecondaryMetric("Linear |a|", "${"%.2f".format(lastLinearAccel.magnitude())} m/s²")
            ),
            statusNote = if (bias != null) "Zero bias applied (${bias!!.sampleCount} samples)" else "Uncalibrated raw vector"
        )
    }
}
