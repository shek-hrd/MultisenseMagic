package com.multisensemagic.core

import com.multisensemagic.core.dsp.Fft
import com.multisensemagic.core.dsp.RingDownAnalyzer
import com.multisensemagic.core.dsp.SignalMath
import com.multisensemagic.core.dsp.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

class DspAndFftTest {

    @Test
    fun `basic statistics compute mean variance stdDev rms and median`() {
        val values = doubleArrayOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0)
        assertEquals(5.0, SignalMath.mean(values), 1e-9)
        assertEquals(4.0, SignalMath.variance(values), 1e-9)
        assertEquals(2.0, SignalMath.stdDev(values), 1e-9)
        assertEquals(4.5, SignalMath.median(values), 1e-9)
        assertEquals(5.3851648, SignalMath.rms(values), 1e-5)
    }

    @Test
    fun `fft detects exact sine frequency using parabolic interpolation`() {
        val sampleRate = 48000.0
        val size = 4096
        val targetFreq = 440.0
        val samples = DoubleArray(size) { i ->
            0.7 * sin(2.0 * PI * targetFreq * i / sampleRate)
        }

        val analysis = Fft.analyzeDominantFrequency(samples, sampleRate, minHz = 40.0, maxHz = 5000.0)
        assertEquals(440.0, analysis.peakFrequencyHz, 0.35)
        assertTrue("Expected high SNR for clean sine, got ${analysis.snrDb}", analysis.snrDb > 25.0)
        assertTrue("Clean 0.7 amplitude should not clip", analysis.clippedFraction == 0.0)
    }

    @Test
    fun `fft flags clipping when waveform saturates`() {
        val sampleRate = 44100.0
        val size = 2048
        val samples = DoubleArray(size) { i ->
            (2.5 * sin(2.0 * PI * 320.0 * i / sampleRate)).coerceIn(-1.0, 1.0)
        }

        val analysis = Fft.analyzeDominantFrequency(samples, sampleRate, minHz = 40.0, maxHz = 5000.0)
        assertTrue("Expected clippedFraction > 0.2, got ${analysis.clippedFraction}", analysis.clippedFraction > 0.2)
    }

    @Test
    fun `fft detects mains hum frequency accurately`() {
        val sampleRate = 8000.0
        val size = 2048
        val samples = DoubleArray(size) { i ->
            // 50 Hz Czechia/EU mains hum plus faint 100 Hz harmonic
            0.4 * sin(2.0 * PI * 50.0 * i / sampleRate) +
                0.1 * sin(2.0 * PI * 100.0 * i / sampleRate)
        }

        val analysis = Fft.analyzeDominantFrequency(samples, sampleRate, minHz = 20.0, maxHz = 500.0)
        assertEquals(50.0, analysis.peakFrequencyHz, 0.6)
    }

    @Test
    fun `fft handles pure silence gracefully`() {
        val samples = DoubleArray(1024) { 0.0 }
        val analysis = Fft.analyzeDominantFrequency(samples, 44100.0)
        assertEquals(0.0, analysis.peakFrequencyHz, 1e-9)
        assertTrue(analysis.snrDb <= 0.1)
    }

    @Test
    fun `hann window tapers ends to zero and peaks at center`() {
        val w = Fft.hannWindow(64)
        assertEquals(0.0, w.first(), 1e-9)
        assertEquals(0.0, w.last(), 1e-9)
        assertTrue(w[32] > 0.99)
    }

    @Test
    fun `ring down analyzer extracts damped spring frequency`() {
        val sampleRate = 200.0
        val fn = 7.5
        val zeta = 0.08
        val omegaN = 2.0 * PI * fn
        val omegaD = omegaN * kotlin.math.sqrt(1.0 - zeta * zeta)
        val samples = DoubleArray(600) { i ->
            val t = i / sampleRate
            9.81 + if (t < 0.2) 0.0 else 4.0 * exp(-zeta * omegaN * (t - 0.2)) * cos(omegaD * (t - 0.2))
        }

        val result = RingDownAnalyzer.analyze(samples, sampleRate)
        assertNotNull("Expected valid ring-down detection", result)
        assertEquals(fn, result!!.frequencyHz, 0.4)
        assertTrue("Expected positive damping ratio, got ${result.dampingRatio}", result.dampingRatio > 0.01)
    }

    @Test
    fun `vec3 norm and tilt angles match gravity geometry`() {
        val flat = Vec3(0.0, 0.0, 9.81)
        assertEquals(9.81, flat.magnitude(), 1e-6)
        assertEquals(0.0, SignalMath.pitchDegrees(flat), 0.1)
        assertEquals(0.0, SignalMath.rollDegrees(flat), 0.1)

        val tilted45 = Vec3(0.0, 9.81 * sin(PI / 4.0), 9.81 * cos(PI / 4.0))
        assertEquals(45.0, SignalMath.pitchDegrees(tilted45), 0.2)
    }
}
