package com.multisensemagic.core.measurements

import com.multisensemagic.core.calibration.CalibrationStore
import com.multisensemagic.core.calibration.LinearLeastSquaresFitter
import com.multisensemagic.core.calibration.RunningStatsRefiner
import com.multisensemagic.core.calibration.ScaleOffsetCalibration
import com.multisensemagic.core.calibration.VerificationPoint
import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.MeasurementResult
import com.multisensemagic.core.model.SampleQuality
import com.multisensemagic.core.model.SecondaryMetric
import com.multisensemagic.core.uncertainty.UncertaintyEngine
import com.multisensemagic.core.uncertainty.UncertaintyInput
import kotlin.math.ln
import kotlin.math.pow

/**
 * Ambient light processor supporting:
 * 1) Hardware TYPE_LIGHT lux sensor (Reliable tier)
 * 2) Camera2 EV/ISO/shutter exposure estimate (clearly labeled Estimate tier)
 * Also learns a per-device correction factor when the user enters a known lux reference.
 */
class LightProcessor(
    private val store: CalibrationStore,
    private val storageKey: String = MeasurementIds.LIGHT
) {
    private val stats = RunningStatsRefiner()
    private val verificationPoints = ArrayList<VerificationPoint>()
    private var lastRawLux: Double = 0.0
    private var calibration: ScaleOffsetCalibration? = store.loadScaleOffset(storageKey)

    fun calibrateWithReferenceLux(knownLux: Double): Boolean {
        if (knownLux <= 0.0 || lastRawLux <= 0.1) return false
        verificationPoints.add(VerificationPoint(measured = lastRawLux, reference = knownLux))
        val fit = if (verificationPoints.size >= 2) {
            LinearLeastSquaresFitter.fit(verificationPoints)
        } else {
            ScaleOffsetCalibration(scale = knownLux / lastRawLux, offset = 0.0, sampleCount = 1, residualRmse = 0.0)
        }
        if (fit != null) {
            calibration = fit
            store.saveScaleOffset(storageKey, fit)
            return true
        }
        return false
    }

    fun clearCalibration() {
        verificationPoints.clear()
        calibration = null
        store.clear(storageKey)
    }

    fun processHardwareLux(rawLux: Double, timestampNs: Long): MeasurementResult {
        val safeRaw = rawLux.coerceAtLeast(0.0)
        lastRawLux = safeRaw
        val adjusted = (calibration?.apply(safeRaw) ?: safeRaw).coerceAtLeast(0.0)
        stats.add(adjusted)

        val quality = SampleQuality(
            sampleRateHz = 5.0,
            targetRateHz = 5.0,
            sampleCount = stats.count,
            stabilityStdDev = if (stats.count > 2) stats.stdDev * 0.3 else 0.0,
            isSaturated = safeRaw >= 30000.0
        )

        val confidence = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.RELIABLE,
                isCalibrated = calibration != null,
                sampleQuality = quality,
                unit = "lx",
                baseUncertainty = maxOf(5.0, adjusted * 0.12)
            )
        )

        return MeasurementResult(
            measurementId = MeasurementIds.LIGHT,
            title = "Light Level (Illuminance)",
            tier = EvidenceTier.RELIABLE,
            activeMethod = "Hardware Ambient-Light Sensor (TYPE_LIGHT)",
            value = adjusted,
            formattedValue = "${"%.0f".format(adjusted)} lx",
            unit = "lx",
            sampleQuality = quality,
            confidence = confidence,
            secondaryMetrics = listOf(
                SecondaryMetric("Condition", classifyLight(adjusted)),
                SecondaryMetric("Raw", "${"%.0f".format(safeRaw)} lx"),
                SecondaryMetric("Scale", "${"%.2f".format(calibration?.scale ?: 1.0)}×")
            ),
            statusNote = if (calibration != null) "Reference-calibrated (${calibration!!.sampleCount} pt)" else "Factory sensor output"
        )
    }

    /**
     * Converts Camera2 exposure metadata + Y-plane mean luma into an approximate lux estimate.
     * Standard photographic exposure approximation: EV_100 = log2(N^2 / t) - log2(ISO / 100), Lux ~ 2.5 * 2^(EV_100)
     */
    fun processCameraExposure(
        meanLuma0to255: Double,
        apertureFNumber: Double,
        exposureTimeSec: Double,
        iso: Double
    ): MeasurementResult {
        val n = apertureFNumber.coerceAtLeast(1.0)
        val t = exposureTimeSec.coerceAtLeast(1e-5)
        val s = iso.coerceAtLeast(25.0)

        val ev = ln((n * n) / t) / ln(2.0) - ln(s / 100.0) / ln(2.0)
        val lumaFactor = (meanLuma0to255 / 128.0).coerceIn(0.15, 3.0)
        val rawLux = (2.5 * 2.0.pow(ev) * lumaFactor).coerceIn(1.0, 120_000.0)
        lastRawLux = rawLux

        val adjusted = (calibration?.apply(rawLux) ?: rawLux).coerceAtLeast(0.0)
        stats.add(adjusted)

        val quality = SampleQuality(
            sampleRateHz = 6.0,
            targetRateHz = 8.0,
            sampleCount = stats.count,
            stabilityStdDev = if (stats.count > 2) stats.stdDev * 0.4 else adjusted * 0.15,
            isSaturated = meanLuma0to255 >= 248.0
        )

        val confidence = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.ESTIMATE,
                isCalibrated = calibration != null,
                sampleQuality = quality,
                unit = "lx",
                baseUncertainty = maxOf(15.0, adjusted * 0.35)
            )
        )

        return MeasurementResult(
            measurementId = MeasurementIds.LIGHT,
            title = "Light Level (Illuminance)",
            tier = EvidenceTier.ESTIMATE,
            activeMethod = "Camera2 exposure estimate (EV/ISO/shutter fallback)",
            value = adjusted,
            formattedValue = "~${"%.0f".format(adjusted)} lx",
            unit = "lx",
            sampleQuality = quality,
            confidence = confidence,
            secondaryMetrics = listOf(
                SecondaryMetric("Condition", classifyLight(adjusted)),
                SecondaryMetric("EV100", "${"%.1f".format(ev)}"),
                SecondaryMetric("ISO/Exp", "ISO ${"%.0f".format(s)} • 1/${"%.0f".format(1.0 / t)}s")
            ),
            statusNote = "Reflectance-based estimate (~18% grey scene assumed)"
        )
    }

    private fun classifyLight(lux: Double): String = when {
        lux < 10 -> "Very dark"
        lux < 80 -> "Dim room"
        lux < 300 -> "Indoor living"
        lux < 750 -> "Bright office"
        lux < 5000 -> "Overcast / window"
        else -> "Direct daylight"
    }
}
