package com.multisensemagic.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

data class FrequencyAnalysis(
    val peakFrequencyHz: Double,
    val peakMagnitude: Double,
    val snrDb: Double,
    val rmsAmplitude: Double,
    val clippedFraction: Double,
    val spectrumMagnitudes: DoubleArray,
    val frequencyResolutionHz: Double,
    val displayMaxHz: Double
)

/**
 * Pure-Kotlin radix-2 Cooley-Tukey FFT with Hann windowing, parabolic peak
 * interpolation, SNR estimation, and waveform clipping detection.
 */
object Fft {

    fun hannWindow(size: Int): DoubleArray {
        if (size <= 1) return DoubleArray(size) { 1.0 }
        return DoubleArray(size) { i ->
            0.5 * (1.0 - cos(2.0 * PI * i / (size - 1)))
        }
    }

    /** Computes in-place radix-2 Cooley-Tukey FFT. Array lengths must be a power of 2. */
    fun fft(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        require(n > 0 && (n and (n - 1)) == 0) { "FFT size must be a power of 2, got $n" }
        require(imag.size == n) { "Imaginary array length must match real array length" }

        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }

        // Iterative butterfly stages
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val ang = -2.0 * PI / len
            val wLenR = cos(ang)
            val wLenI = sin(ang)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                for (k in 0 until half) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + half] * wR - imag[i + k + half] * wI
                    val vI = real[i + k + half] * wI + imag[i + k + half] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + half] = uR - vR
                    imag[i + k + half] = uI - vI
                    val nextWR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }

    fun analyzeDominantFrequency(
        samples: DoubleArray,
        sampleRateHz: Double,
        minHz: Double = 20.0,
        maxHz: Double = 5000.0,
        clipThreshold: Double = 0.98,
        displayBins: Int = 64
    ): FrequencyAnalysis {
        if (samples.size < 32 || sampleRateHz <= 0.0) {
            return FrequencyAnalysis(0.0, 0.0, 0.0, 0.0, 0.0, DoubleArray(0), 0.0, maxHz)
        }

        val rms = SignalMath.rms(samples)
        var clipped = 0
        val mean = SignalMath.mean(samples)
        for (s in samples) {
            if (abs(s) >= clipThreshold) clipped++
        }
        val clippedFraction = clipped.toDouble() / samples.size

        if (rms < 1e-6) {
            return FrequencyAnalysis(0.0, 0.0, 0.0, rms, clippedFraction, DoubleArray(displayBins), sampleRateHz / samples.size, maxHz)
        }

        // Largest power of 2 <= samples.size
        var n = 1
        while (n shl 1 <= samples.size) n = n shl 1

        val window = hannWindow(n)
        val real = DoubleArray(n) { i -> (samples[i] - mean) * window[i] }
        val imag = DoubleArray(n)
        fft(real, imag)

        val half = n / 2
        val df = sampleRateHz / n
        val mags = DoubleArray(half) { i -> sqrt(real[i] * real[i] + imag[i] * imag[i]) }

        val minBin = (minHz / df).toInt().coerceIn(1, max(1, half - 2))
        val maxBin = (maxHz / df).toInt().coerceIn(minBin + 1, half - 2)

        var peakBin = minBin
        var peakMag = 0.0
        for (k in minBin..maxBin) {
            if (mags[k] > peakMag) {
                peakMag = mags[k]
                peakBin = k
            }
        }

        // Parabolic interpolation on log-magnitude spectrum for sub-bin accuracy
        val interpOffset = if (peakBin in 1 until half - 1 && peakMag > 1e-12) {
            val alpha = kotlin.math.ln(max(mags[peakBin - 1], 1e-12))
            val beta = kotlin.math.ln(max(mags[peakBin], 1e-12))
            val gamma = kotlin.math.ln(max(mags[peakBin + 1], 1e-12))
            val denom = alpha - 2.0 * beta + gamma
            if (abs(denom) > 1e-12) {
                (0.5 * (alpha - gamma) / denom).coerceIn(-0.5, 0.5)
            } else {
                0.0
            }
        } else {
            0.0
        }

        val peakFreq = (peakBin + interpOffset) * df

        // Estimate noise floor using median magnitude outside immediate peak lobe
        val noiseSamples = ArrayList<Double>(maxBin - minBin + 1)
        for (k in minBin..maxBin) {
            if (abs(k - peakBin) > 3) noiseSamples.add(mags[k])
        }
        val noiseFloor = if (noiseSamples.isNotEmpty()) {
            SignalMath.median(noiseSamples.toDoubleArray()).coerceAtLeast(1e-9)
        } else {
            1e-9
        }
        val snrDb = (20.0 * log10(max(peakMag, 1e-9) / noiseFloor)).coerceAtLeast(0.0)

        // Downsample magnitude spectrum for lightweight mobile rendering
        val shownMaxHz = minOf(maxHz, sampleRateHz / 2.0)
        val shownMaxBin = ((shownMaxHz / df).toInt()).coerceIn(1, half - 1)
        val downsampled = DoubleArray(displayBins) { b ->
            val start = (b * shownMaxBin) / displayBins
            val end = max(start + 1, ((b + 1) * shownMaxBin) / displayBins).coerceAtMost(half)
            var m = 0.0
            for (k in start until end) if (mags[k] > m) m = mags[k]
            m
        }

        return FrequencyAnalysis(
            peakFrequencyHz = peakFreq,
            peakMagnitude = peakMag,
            snrDb = snrDb,
            rmsAmplitude = rms,
            clippedFraction = clippedFraction,
            spectrumMagnitudes = downsampled,
            frequencyResolutionHz = df,
            displayMaxHz = shownMaxHz
        )
    }
}
