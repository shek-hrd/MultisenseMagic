package com.multisensemagic.core.measurements

import com.multisensemagic.core.calibration.CalibrationStore
import com.multisensemagic.core.calibration.RunningStatsRefiner
import com.multisensemagic.core.calibration.ScaleOffsetCalibration
import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.MeasurementResult
import com.multisensemagic.core.model.SampleQuality
import com.multisensemagic.core.model.SecondaryMetric
import com.multisensemagic.core.uncertainty.UncertaintyEngine
import com.multisensemagic.core.uncertainty.UncertaintyInput

/**
 * Speed estimator supporting:
 * 1) GPS speed (Reliable tier outdoors)
 * 2) Camera horizontal centroid shift scaled by a user-entered reference scene width (Estimate tier)
 */
class SpeedProcessor(
    private val store: CalibrationStore,
    private val storageKey: String = MeasurementIds.SPEED
) {
    private val gpsStats = RunningStatsRefiner()
    private val camStats = RunningStatsRefiner()
    private var lastTimestampNs: Long = 0L
    private var referenceCalibration: ScaleOffsetCalibration? = store.loadScaleOffset(storageKey)

    var referenceWidthMeters: Double = referenceCalibration?.scale ?: 4.0
        private set

    fun setReferenceWidth(meters: Double) {
        if (meters > 0.1 && meters < 500.0) {
            referenceWidthMeters = meters
            val cal = ScaleOffsetCalibration(scale = meters, offset = 0.0, sampleCount = 1, residualRmse = 0.0)
            referenceCalibration = cal
            store.saveScaleOffset(storageKey, cal)
        }
    }

    fun reset() {
        gpsStats.reset()
        camStats.reset()
        lastTimestampNs = 0L
    }

    fun processGpsSpeed(
        speedMetersPerSec: Double,
        accuracyMetersPerSec: Double,
        timestampNs: Long,
        provider: String = "gps"
    ): MeasurementResult {
        val clampedMps = speedMetersPerSec.coerceAtLeast(0.0)
        val kmh = clampedMps * 3.6
        val rateHz = if (lastTimestampNs > 0L && timestampNs > lastTimestampNs) {
            1_000_000_000.0 / (timestampNs - lastTimestampNs).toDouble()
        } else {
            1.0
        }
        lastTimestampNs = timestampNs
        gpsStats.add(kmh)

        val quality = SampleQuality(
            sampleRateHz = rateHz,
            targetRateHz = 1.0,
            jitterFraction = 0.08,
            sampleCount = gpsStats.count,
            stabilityStdDev = if (gpsStats.count > 2) gpsStats.stdDev * 0.25 else 0.0
        )

        val confidence = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.RELIABLE,
                isCalibrated = true,
                sampleQuality = quality,
                unit = "km/h",
                baseUncertainty = (accuracyMetersPerSec * 3.6).coerceAtLeast(0.8)
            )
        )

        return MeasurementResult(
            measurementId = MeasurementIds.SPEED,
            title = "Approximate Speed",
            tier = EvidenceTier.RELIABLE,
            activeMethod = "LocationManager ($provider) Doppler/fix speed",
            value = kmh,
            formattedValue = "${"%.1f".format(kmh)} km/h",
            unit = "km/h",
            sampleQuality = quality,
            confidence = confidence,
            secondaryMetrics = listOf(
                SecondaryMetric("m/s", "${"%.2f".format(clampedMps)} m/s"),
                SecondaryMetric("Avg", "${"%.1f".format(gpsStats.mean)} km/h"),
                SecondaryMetric("Fixes", "${gpsStats.count}")
            ),
            statusNote = "Provider accuracy ~±${"%.1f".format(accuracyMetersPerSec * 3.6)} km/h"
        )
    }

    fun processCameraShiftSpeed(
        normalizedShift: Double,
        deltaTimeSec: Double,
        referenceWidthMeters: Double = this.referenceWidthMeters
    ): MeasurementResult {
        val dt = deltaTimeSec.coerceAtLeast(0.02)
        val distanceMeters = normalizedShift.coerceIn(0.0, 1.0) * referenceWidthMeters
        val mps = distanceMeters / dt
        val kmh = mps * 3.6
        camStats.add(kmh)

        val quality = SampleQuality(
            sampleRateHz = 1.0 / dt,
            targetRateHz = 8.0,
            jitterFraction = 0.15,
            sampleCount = camStats.count,
            stabilityStdDev = if (camStats.count > 2) camStats.stdDev * 0.4 else 1.5
        )

        val confidence = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.ESTIMATE,
                isCalibrated = referenceCalibration != null,
                sampleQuality = quality,
                unit = "km/h",
                baseUncertainty = maxOf(1.5, kmh * 0.22)
            )
        )

        return MeasurementResult(
            measurementId = MeasurementIds.SPEED,
            title = "Approximate Speed",
            tier = EvidenceTier.ESTIMATE,
            activeMethod = "Camera2 gradient-centroid shift (${"%.1f".format(referenceWidthMeters)} m scene ref)",
            value = kmh,
            formattedValue = "${"%.1f".format(kmh)} km/h",
            unit = "km/h",
            sampleQuality = quality,
            confidence = confidence,
            secondaryMetrics = listOf(
                SecondaryMetric("m/s", "${"%.2f".format(mps)} m/s"),
                SecondaryMetric("Ref Width", "${"%.1f".format(referenceWidthMeters)} m"),
                SecondaryMetric("Frames", "${camStats.count}")
            ),
            statusNote = "Fallback estimate — keep phone stationary and perpendicular to motion."
        )
    }
}
