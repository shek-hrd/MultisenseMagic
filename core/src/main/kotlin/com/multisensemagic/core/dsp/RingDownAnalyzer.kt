package com.multisensemagic.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln

data class RingDownResult(
    val frequencyHz: Double,
    val dampingRatio: Double,
    val peakAmplitude: Double,
    val snrDb: Double
)

/**
 * Extracts natural oscillation frequency and damping ratio from a free-response
 * accelerometer ring-down (e.g., phone resting on foam after press-and-release).
 */
object RingDownAnalyzer {

    fun analyze(
        accelZ: DoubleArray,
        sampleRateHz: Double,
        minHz: Double = 1.5,
        maxHz: Double = 40.0
    ): RingDownResult? {
        if (accelZ.size < 64 || sampleRateHz < 20.0) return null

        val mean = SignalMath.mean(accelZ)
        val centered = DoubleArray(accelZ.size) { i -> accelZ[i] - mean }

        // Locate main excitation peak
        var peakIdx = 0
        var peakAbs = 0.0
        for (i in centered.indices) {
            val a = abs(centered[i])
            if (a > peakAbs) {
                peakAbs = a
                peakIdx = i
            }
        }
        if (peakAbs < 0.25) return null

        val postPeak = centered.copyOfRange(peakIdx, centered.size)
        if (postPeak.size < 48) return null

        // Zero-pad slightly for fine FFT interpolation on short ring-downs
        val targetLen = nextPow2(maxOf(512, postPeak.size))
        val padded = DoubleArray(targetLen)
        postPeak.copyInto(padded, 0, 0, postPeak.size)

        val fft = Fft.analyzeDominantFrequency(
            samples = padded,
            sampleRateHz = sampleRateHz,
            minHz = minHz,
            maxHz = maxHz,
            clipThreshold = 1e9
        )
        if (fft.peakFrequencyHz <= 0.0) return null

        // Estimate damping ratio via logarithmic decrement across early positive peaks
        val peaks = ArrayList<Double>()
        for (i in 1 until postPeak.size - 1) {
            if (postPeak[i] > postPeak[i - 1] && postPeak[i] >= postPeak[i + 1] && postPeak[i] > peakAbs * 0.12) {
                peaks.add(postPeak[i])
            }
        }
        val zeta = if (peaks.size >= 3) {
            val ratio = (peaks[0] / peaks[2]).coerceAtLeast(1.001)
            val delta = ln(ratio) / 2.0
            (delta / kotlin.math.sqrt(4.0 * PI * PI + delta * delta)).coerceIn(0.005, 0.8)
        } else {
            0.05
        }

        return RingDownResult(
            frequencyHz = fft.peakFrequencyHz,
            dampingRatio = zeta,
            peakAmplitude = peakAbs,
            snrDb = fft.snrDb
        )
    }

    private fun nextPow2(x: Int): Int {
        var n = 1
        while (n < x) n = n shl 1
        return n
    }
}
