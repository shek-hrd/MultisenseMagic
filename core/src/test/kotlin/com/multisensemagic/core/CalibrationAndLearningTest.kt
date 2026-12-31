package com.multisensemagic.core

import com.multisensemagic.core.calibration.InMemoryCalibrationStore
import com.multisensemagic.core.calibration.LinearLeastSquaresFitter
import com.multisensemagic.core.calibration.RunningStatsRefiner
import com.multisensemagic.core.calibration.ScaleOffsetCalibration
import com.multisensemagic.core.calibration.TwoPointSpringCalibration
import com.multisensemagic.core.calibration.VerificationPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationAndLearningTest {

    @Test
    fun `linear least squares recovers exact scale and offset from noisy anchors`() {
        // true: y = 1.08 * x - 12.0
        val points = listOf(
            VerificationPoint(measured = 100.0, reference = 96.0),
            VerificationPoint(measured = 200.0, reference = 204.0),
            VerificationPoint(measured = 500.0, reference = 528.0),
            VerificationPoint(measured = 1000.0, reference = 1068.0)
        )

        val fit = LinearLeastSquaresFitter.fit(points)
        assertNotNull(fit)
        assertEquals(1.08, fit!!.scale, 1e-6)
        assertEquals(-12.0, fit.offset, 1e-6)
        assertEquals(0.0, fit.residualRmse, 1e-6)
    }

    @Test
    fun `linear fit with single point adjusts offset only`() {
        val fit = LinearLeastSquaresFitter.fit(listOf(VerificationPoint(measured = 105.0, reference = 100.0)))
        assertNotNull(fit)
        assertEquals(1.0, fit!!.scale, 1e-9)
        assertEquals(-5.0, fit.offset, 1e-9)
    }

    @Test
    fun `running stats refiner converges mean and shrinks standard error`() {
        val refiner = RunningStatsRefiner()
        val data = listOf(10.2, 9.8, 10.1, 9.9, 10.0, 10.05, 9.95, 10.0)
        data.forEach { refiner.add(it) }

        assertEquals(8, refiner.count)
        assertEquals(10.0, refiner.mean, 0.05)
        assertTrue("Standard error should be smaller than sample stdDev", refiner.standardError < refiner.stdDev)
    }

    @Test
    fun `two point spring calibration solves unknown mass without foam constant`() {
        // Suppose phone effective mass = 200g, k = arbitrary.
        // f0 = 10.0 Hz (alone)
        // f1 = 10 * sqrt(200 / (200 + 500)) = 5.345225 Hz (with 500g water bottle)
        // f2 = 10 * sqrt(200 / (200 + 300)) = 6.324555 Hz (unknown 300g object)
        val cal = TwoPointSpringCalibration(
            baselineHz = 10.0,
            referenceMassGrams = 500.0,
            referenceHz = 5.345225
        )
        val estimated = cal.estimateMassGrams(6.324555)
        assertNotNull(estimated)
        assertEquals(300.0, estimated!!, 0.5)
    }

    @Test
    fun `two point spring calibration rejects impossible upward frequency shift`() {
        val cal = TwoPointSpringCalibration(
            baselineHz = 10.0,
            referenceMassGrams = 500.0,
            referenceHz = 5.35
        )
        // Adding mass cannot raise the natural frequency above unloaded baseline
        assertEquals(null, cal.estimateMassGrams(10.5))
    }

    @Test
    fun `in memory calibration store persists and retrieves scale offset profile`() {
        val store = InMemoryCalibrationStore()
        val profile = ScaleOffsetCalibration(scale = 1.05, offset = -2.5, sampleCount = 6, residualRmse = 0.8)
        store.saveScaleOffset("light_camera", profile)

        val loaded = store.loadScaleOffset("light_camera")
        assertEquals(profile, loaded)
    }
}
