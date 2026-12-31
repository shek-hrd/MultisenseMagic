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

/**
 * Magnetometer delta-B anomaly detector. Prefers uncalibrated raw streams so
 * OS hard-iron drift compensation does not mask real nearby field changes.
 */
class MagneticProcessor(
    private val store: CalibrationStore,
    private val storageKey: String = MeasurementIds.MAGNETIC
) {
    private val recentSamples = ArrayDeque<Vec3>()
    private val recentTimestamps = ArrayDeque<Long>()
    private val maxWindow = 60
    private var usingUncalibrated = false

    private var baseline: BiasVec3Calibration? = store.loadBiasVec3(storageKey)
    private var lastSample: Vec3 = Vec3(0.0, 0.0, 0.0)

    fun isCalibrated(): Boolean = baseline != null

    fun addSample(raw: Vec3, timestampNs: Long, isUncalibrated: Boolean) {
        usingUncalibrated = isUncalibrated
        lastSample = raw
        if (recentSamples.size >= maxWindow) {
            recentSamples.removeFirst()
            recentTimestamps.removeFirst()
        }
        recentSamples.addLast(raw)
        recentTimestamps.addLast(timestampNs)
    }

    fun captureBaseline(): Boolean {
        if (recentSamples.size < 5) return false
        val avg = SignalMath.meanVec3(recentSamples.toList())
        val b = BiasVec3Calibration(avg.x, avg.y, avg.z, recentSamples.size)
        baseline = b
        store.saveBiasVec3(storageKey, b)
        return true
    }

    fun clearBaseline() {
        baseline = null
        store.clear(storageKey)
    }

    fun processCurrent(): MeasurementResult {
        val totalMag = lastSample.magnitude()
        val deltaVec = baseline?.let { lastSample - it.toVec3() } ?: Vec3(0.0, 0.0, 0.0)
        val deltaMag = if (baseline != null) deltaVec.magnitude() else totalMag

        val (hz, jitter) = SignalMath.sampleTimingStats(recentTimestamps.toList())
        val mags = DoubleArray(recentSamples.size) { i -> recentSamples.elementAt(i).magnitude() }
        val spread = if (mags.size > 2) SignalMath.stdDev(mags) else 0.0
        val saturated = totalMag > 1200.0

        val quality = SampleQuality(
            sampleRateHz = hz,
            targetRateHz = 50.0,
            jitterFraction = jitter,
            sampleCount = recentSamples.size,
            stabilityStdDev = spread,
            isSaturated = saturated
        )

        val confidence = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.RELIABLE,
                isCalibrated = baseline != null,
                sampleQuality = quality,
                unit = "µT",
                baseUncertainty = 1.5
            )
        )

        val acNote = if (hz in 1.0..120.0) {
            "Max ~${"%.0f".format(hz / 2.0)} Hz Nyquist (50/60 Hz AC aliases)"
        } else {
            "Sample rate ${"%.0f".format(hz)} Hz"
        }

        val anomaly = when {
            baseline == null -> "Set baseline first"
            deltaMag < 5.0 -> "Normal"
            deltaMag < 25.0 -> "Mild anomaly"
            deltaMag < 100.0 -> "Strong anomaly"
            else -> "Very strong / magnet"
        }

        return MeasurementResult(
            measurementId = MeasurementIds.MAGNETIC,
            title = "Magnetic-Field Changes",
            tier = EvidenceTier.RELIABLE,
            activeMethod = if (usingUncalibrated) "Magnetometer (Uncalibrated Raw) + baseline subtraction" else "Magnetometer (Calibrated) + baseline subtraction",
            value = deltaMag,
            formattedValue = if (baseline != null) "Δ ${"%.1f".format(deltaMag)} µT" else "${"%.1f".format(totalMag)} µT",
            unit = "µT",
            sampleQuality = quality,
            confidence = confidence,
            secondaryMetrics = listOf(
                SecondaryMetric("Total |B|", "${"%.1f".format(totalMag)} µT"),
                SecondaryMetric("State", anomaly),
                SecondaryMetric("ΔZ", if (baseline != null) "${"%+.1f".format(deltaVec.z)} µT" else "--")
            ),
            statusNote = acNote
        )
    }
}
