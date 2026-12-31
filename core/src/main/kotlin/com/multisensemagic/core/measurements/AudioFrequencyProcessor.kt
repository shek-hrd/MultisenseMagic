package com.multisensemagic.core.measurements

import com.multisensemagic.core.calibration.CalibrationStore
import com.multisensemagic.core.calibration.RunningStatsRefiner
import com.multisensemagic.core.calibration.ScaleOffsetCalibration
import com.multisensemagic.core.dsp.Fft
import com.multisensemagic.core.dsp.FrequencyAnalysis
import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.MeasurementResult
import com.multisensemagic.core.model.SampleQuality
import com.multisensemagic.core.model.SecondaryMetric
import com.multisensemagic.core.uncertainty.UncertaintyEngine
import com.multisensemagic.core.uncertainty.UncertaintyInput
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Audible frequency estimator using Hann-windowed radix-2 FFT, parabolic peak interpolation,
 * musical-note mapping, mains-hum hint, SNR, and clipping detection.
 */
class AudioFrequencyProcessor(
    private val store: CalibrationStore,
    private val storageKey: String = MeasurementIds.AUDIO_FREQ
) {
    private val history = RunningStatsRefiner()
    private var lastAnalysis: FrequencyAnalysis? = null
    private var calibration: ScaleOffsetCalibration? = store.loadScaleOffset(storageKey)
    private var noiseFloorRms: Double = 0.0

    fun lastSpectrum(): FrequencyAnalysis? = lastAnalysis

    fun captureQuietBaseline(): Boolean {
        val rms = lastAnalysis?.rmsAmplitude ?: return false
        noiseFloorRms = rms
        store.saveScaleOffset(
            storageKey,
            ScaleOffsetCalibration(scale = 1.0, offset = 0.0, sampleCount = 1, residualRmse = rms)
        )
        calibration = store.loadScaleOffset(storageKey)
        return true
    }

    fun resetHistory() {
        history.reset()
    }

    fun processPcmFrame(samples: DoubleArray, sampleRateHz: Double): MeasurementResult {
        val analysis = Fft.analyzeDominantFrequency(
            samples = samples,
            sampleRateHz = sampleRateHz,
            minHz = 35.0,
            maxHz = 4500.0
        )
        lastAnalysis = analysis

        val rawFreq = analysis.peakFrequencyHz
        if (rawFreq > 0.0 && analysis.snrDb > 10.0) {
            if (history.count > 0 && kotlin.math.abs(rawFreq - history.mean) > 40.0) {
                history.reset()
            }
            history.add(rawFreq)
        }

        val spread = if (history.count >= 3) history.stdDev else analysis.frequencyResolutionHz
        val quality = SampleQuality(
            sampleRateHz = sampleRateHz,
            targetRateHz = 44100.0,
            jitterFraction = 0.01,
            snrDb = analysis.snrDb,
            clippedFraction = analysis.clippedFraction,
            sampleCount = samples.size,
            stabilityStdDev = spread,
            isSaturated = analysis.clippedFraction > 0.08
        )

        val confidence = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.RELIABLE,
                isCalibrated = true, // Quartz-clocked AudioRecord has minimal frequency drift
                sampleQuality = quality,
                unit = "Hz",
                baseUncertainty = maxOf(0.4, analysis.frequencyResolutionHz * 0.2)
            )
        )

        val mainsHint = when {
            rawFreq in 48.0..52.0 -> "50 Hz EU mains hum"
            rawFreq in 97.5..102.5 -> "100 Hz (2× 50 Hz mains)"
            rawFreq in 58.0..62.0 -> "60 Hz mains hum"
            rawFreq in 117.5..122.5 -> "120 Hz (2× 60 Hz mains)"
            else -> "General tone"
        }

        return MeasurementResult(
            measurementId = MeasurementIds.AUDIO_FREQ,
            title = "Audible Frequency & Hum",
            tier = EvidenceTier.RELIABLE,
            activeMethod = "Microphone PCM + Hann FFT + parabolic peak interpolation",
            value = rawFreq,
            formattedValue = if (rawFreq > 0.0) "${"%.1f".format(rawFreq)} Hz" else "-- Hz",
            unit = "Hz",
            sampleQuality = quality,
            confidence = confidence,
            secondaryMetrics = listOf(
                SecondaryMetric("Note", if (rawFreq > 0.0) nearestNote(rawFreq) else "--"),
                SecondaryMetric("SNR", "${"%.1f".format(analysis.snrDb)} dB"),
                SecondaryMetric("Clipped", "${"%.1f".format(analysis.clippedFraction * 100.0)}%"),
                SecondaryMetric("Hint", mainsHint)
            ),
            statusNote = if (noiseFloorRms > 0.0) {
                "Quiet baseline captured (RMS ${"%.4f".format(noiseFloorRms)})"
            } else {
                "Sample rate ${"%.0f".format(sampleRateHz)} Hz • bin ${"%.1f".format(analysis.frequencyResolutionHz)} Hz"
            }
        )
    }

    private fun nearestNote(freqHz: Double): String {
        if (freqHz <= 0.0) return "--"
        val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        val midi = (69.0 + 12.0 * ln(freqHz / 440.0) / ln(2.0)).roundToInt()
        if (midi !in 12..120) return "--"
        val note = names[midi % 12]
        val octave = (midi / 12) - 1
        return "$note$octave"
    }
}
