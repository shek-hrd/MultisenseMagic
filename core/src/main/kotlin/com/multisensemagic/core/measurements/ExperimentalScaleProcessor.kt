package com.multisensemagic.core.measurements

import com.multisensemagic.core.calibration.CalibrationStore
import com.multisensemagic.core.calibration.TwoPointSpringCalibration
import com.multisensemagic.core.dsp.RingDownAnalyzer
import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.MeasurementResult
import com.multisensemagic.core.model.SampleQuality
import com.multisensemagic.core.model.SecondaryMetric
import com.multisensemagic.core.uncertainty.UncertaintyEngine
import com.multisensemagic.core.uncertainty.UncertaintyInput

/**
 * Phase 2 preview / Experimental Lab module:
 * Estimates unknown mass on a compressible foam/sponge surface by measuring the
 * downward shift in natural bounce frequency after gentle press-and-release.
 */
class ExperimentalScaleProcessor(
    private val store: CalibrationStore,
    private val storageKey: String = MeasurementIds.SPRING_SCALE
) {
    private var baselineHz: Double? = null
    private var calibration: TwoPointSpringCalibration? = store.loadSpringCalibration(storageKey)

    fun hasBaseline(): Boolean = baselineHz != null || calibration != null
    fun isCalibrated(): Boolean = calibration?.isValid() == true
    fun currentCalibration(): TwoPointSpringCalibration? = calibration

    fun captureBaseline(accelZ: DoubleArray, sampleRateHz: Double): Double? {
        val result = RingDownAnalyzer.analyze(accelZ, sampleRateHz) ?: return null
        baselineHz = result.frequencyHz
        return result.frequencyHz
    }

    fun captureReference(accelZ: DoubleArray, sampleRateHz: Double, referenceMassGrams: Double): Double? {
        val f0 = baselineHz ?: calibration?.baselineHz ?: return null
        val result = RingDownAnalyzer.analyze(accelZ, sampleRateHz) ?: return null
        if (result.frequencyHz >= f0) return null
        val cal = TwoPointSpringCalibration(
            baselineHz = f0,
            referenceMassGrams = referenceMassGrams,
            referenceHz = result.frequencyHz
        )
        calibration = cal
        store.saveSpringCalibration(storageKey, cal)
        return result.frequencyHz
    }

    fun clearCalibration() {
        baselineHz = null
        calibration = null
        store.clear(storageKey)
    }

    fun estimateMass(accelZ: DoubleArray, sampleRateHz: Double): MeasurementResult {
        val ring = RingDownAnalyzer.analyze(accelZ, sampleRateHz)
        val cal = calibration
        val estMass = if (ring != null && cal != null) cal.estimateMassGrams(ring.frequencyHz) else null

        val quality = SampleQuality(
            sampleRateHz = sampleRateHz,
            targetRateHz = 200.0,
            snrDb = ring?.snrDb ?: 0.0,
            sampleCount = accelZ.size,
            stabilityStdDev = estMass?.times(0.18) ?: 0.0
        )

        val confidence = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.EXPERIMENTAL,
                isCalibrated = cal?.isValid() == true,
                sampleQuality = quality,
                unit = "g",
                baseUncertainty = maxOf(25.0, (estMass ?: 100.0) * 0.20)
            )
        )

        val note = when {
            ring == null -> "Bounce too weak — press gently on foam and release cleanly."
            cal == null -> "Detected f = ${"%.2f".format(ring.frequencyHz)} Hz. Complete f0 & known-mass calibration."
            estMass == null -> "Measured ${"%.2f".format(ring.frequencyHz)} Hz >= unloaded baseline (${"%.2f".format(cal.baselineHz)} Hz)."
            else -> "f0=${"%.1f".format(cal.baselineHz)}Hz • f1=${"%.1f".format(cal.referenceHz)}Hz (${"%.0f".format(cal.referenceMassGrams)}g)"
        }

        return MeasurementResult(
            measurementId = MeasurementIds.SPRING_SCALE,
            title = "Spring-Surface Mass Estimator",
            tier = EvidenceTier.EXPERIMENTAL,
            activeMethod = "Two-point modal ring-down frequency shift",
            value = estMass ?: 0.0,
            formattedValue = if (estMass != null) "~${"%.0f".format(estMass)} g" else "-- g",
            unit = "g",
            sampleQuality = quality,
            confidence = confidence,
            secondaryMetrics = listOf(
                SecondaryMetric("Measured f", if (ring != null) "${"%.2f".format(ring.frequencyHz)} Hz" else "--"),
                SecondaryMetric("Damping ζ", if (ring != null) "${"%.3f".format(ring.dampingRatio)}" else "--"),
                SecondaryMetric("Ref Mass", if (cal != null) "${"%.0f".format(cal.referenceMassGrams)} g" else "--")
            ),
            statusNote = note
        )
    }
}
