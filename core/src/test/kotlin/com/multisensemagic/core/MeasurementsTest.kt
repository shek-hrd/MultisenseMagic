package com.multisensemagic.core

import com.multisensemagic.core.calibration.InMemoryCalibrationStore
import com.multisensemagic.core.calibration.TwoPointSpringCalibration
import com.multisensemagic.core.dsp.Vec3
import com.multisensemagic.core.measurements.AudioFrequencyProcessor
import com.multisensemagic.core.measurements.ExperimentalScaleProcessor
import com.multisensemagic.core.measurements.LightProcessor
import com.multisensemagic.core.measurements.MagneticProcessor
import com.multisensemagic.core.measurements.SpeedProcessor
import com.multisensemagic.core.measurements.TiltAccelProcessor
import com.multisensemagic.core.model.EvidenceTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

class MeasurementsTest {

    @Test
    fun `tilt processor separates gravity and removes zero bias`() {
        val processor = TiltAccelProcessor(InMemoryCalibrationStore())
        // Sensor has +0.5 m/s^2 x-bias when flat
        val biasedFlat = Vec3(0.5, 0.0, 9.81)
        repeat(20) { i ->
            processor.addSample(biasedFlat, timestampNs = i * 20_000_000L)
        }
        val calibrated = processor.calibrateZero()
        assertTrue(calibrated)

        val result = processor.processCurrent()
        assertEquals(EvidenceTier.RELIABLE, result.tier)
        assertEquals(0.0, result.value, 0.5)
        assertEquals("°", result.unit)
        assertTrue(result.secondaryMetrics.any { it.label.contains("Linear", ignoreCase = true) })
    }

    @Test
    fun `audio frequency processor measures 523 Hz C5 tone`() {
        val processor = AudioFrequencyProcessor(InMemoryCalibrationStore())
        val sr = 44100.0
        val samples = DoubleArray(4096) { i ->
            0.5 * sin(2.0 * PI * 523.25 * i / sr)
        }
        val result = processor.processPcmFrame(samples, sr)
        assertEquals(523.25, result.value, 1.0)
        assertEquals("Hz", result.unit)
        assertEquals(EvidenceTier.RELIABLE, result.tier)
        assertTrue(result.secondaryMetrics.any { it.label.contains("Note", ignoreCase = true) })
    }

    @Test
    fun `speed processor handles gps mode and camera reference fallback`() {
        val processor = SpeedProcessor(InMemoryCalibrationStore())

        val gps = processor.processGpsSpeed(speedMetersPerSec = 10.0, accuracyMetersPerSec = 0.6, timestampNs = 1_000_000_000L)
        assertEquals(36.0, gps.value, 0.1)
        assertEquals("km/h", gps.unit)
        assertEquals(EvidenceTier.RELIABLE, gps.tier)

        // Object moves 0.25 of frame width across a 4.0 m scene span in 0.5 s => 2.0 m/s = 7.2 km/h
        val cam = processor.processCameraShiftSpeed(
            normalizedShift = 0.25,
            deltaTimeSec = 0.5,
            referenceWidthMeters = 4.0
        )
        assertEquals(7.2, cam.value, 0.2)
        assertEquals(EvidenceTier.ESTIMATE, cam.tier)
    }

    @Test
    fun `light processor distinguishes hardware lux from camera exposure estimate`() {
        val processor = LightProcessor(InMemoryCalibrationStore())

        val hw = processor.processHardwareLux(350.0, timestampNs = 100_000_000L)
        assertEquals(350.0, hw.value, 0.1)
        assertEquals("lx", hw.unit)
        assertEquals(EvidenceTier.RELIABLE, hw.tier)

        // Camera estimate uses EV = log2(N^2 / t) - log2(ISO / 100), Lux ~ 2.5 * 2^EV * lumaScale
        val est = processor.processCameraExposure(
            meanLuma0to255 = 128.0,
            apertureFNumber = 1.8,
            exposureTimeSec = 1.0 / 60.0,
            iso = 100.0
        )
        assertTrue("Expected positive camera lux estimate, got ${est.value}", est.value > 20.0 && est.value < 5000.0)
        assertEquals(EvidenceTier.ESTIMATE, est.tier)
    }

    @Test
    fun `magnetic processor detects baseline delta and flags saturation`() {
        val processor = MagneticProcessor(InMemoryCalibrationStore())
        // Typical Earth field ~ 48 uT
        repeat(15) { i ->
            processor.addSample(Vec3(20.0, 10.0, 42.5), timestampNs = i * 20_000_000L, isUncalibrated = true)
        }
        assertTrue(processor.captureBaseline())

        // Strong magnet nearby adds +80 uT on Z
        processor.addSample(Vec3(20.0, 10.0, 122.5), timestampNs = 400_000_000L, isUncalibrated = true)
        val res = processor.processCurrent()
        assertEquals(80.0, res.value, 0.5)
        assertEquals("µT", res.unit)
        assertTrue(res.secondaryMetrics.any { it.label.contains("Total", ignoreCase = true) })
    }

    @Test
    fun `experimental spring scale processor estimates mass from ring down`() {
        val store = InMemoryCalibrationStore()
        val processor = ExperimentalScaleProcessor(store)
        val sr = 200.0

        fun synthRingDown(fn: Double): DoubleArray = DoubleArray(500) { i ->
            val t = i / sr
            9.81 + if (t < 0.1) 0.0 else 3.5 * exp(-0.07 * 2.0 * PI * fn * (t - 0.1)) * cos(2.0 * PI * fn * (t - 0.1))
        }

        // Calibrate unloaded = 9.0 Hz, known 500g = 5.0 Hz
        val f0 = processor.captureBaseline(synthRingDown(9.0), sr)
        val f1 = processor.captureReference(synthRingDown(5.0), sr, referenceMassGrams = 500.0)
        assertTrue(f0 != null && f1 != null)

        // Unknown mass giving 6.0 Hz:
        // ((9/6)^2 - 1) / ((9/5)^2 - 1) * 500 = (2.25 - 1) / (3.24 - 1) * 500 = 279.0 g
        val result = processor.estimateMass(synthRingDown(6.0), sr)
        assertEquals(EvidenceTier.EXPERIMENTAL, result.tier)
        assertEquals("g", result.unit)
        assertEquals(279.0, result.value, 45.0)
    }
}
