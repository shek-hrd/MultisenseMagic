package com.multisensemagic.core

import com.multisensemagic.core.model.ConfidenceLevel
import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.SampleQuality
import com.multisensemagic.core.uncertainty.UncertaintyEngine
import com.multisensemagic.core.uncertainty.UncertaintyInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UncertaintyEngineTest {

    @Test
    fun `clean calibrated reliable reading earns high confidence`() {
        val report = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.RELIABLE,
                isCalibrated = true,
                sampleQuality = SampleQuality(
                    sampleRateHz = 100.0,
                    targetRateHz = 50.0,
                    jitterFraction = 0.04,
                    snrDb = 30.0,
                    clippedFraction = 0.0,
                    sampleCount = 60,
                    stabilityStdDev = 0.05
                ),
                unit = "°",
                baseUncertainty = 0.3
            )
        )

        assertEquals(ConfidenceLevel.HIGH, report.level)
        assertTrue(report.uncertaintyPlusMinus <= 0.6)
        assertTrue(report.summary.isNotBlank())
    }

    @Test
    fun `clipping and uncalibrated baseline trigger actionable proposals`() {
        val report = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.ESTIMATE,
                isCalibrated = false,
                sampleQuality = SampleQuality(
                    sampleRateHz = 44100.0,
                    targetRateHz = 44100.0,
                    jitterFraction = 0.02,
                    snrDb = 8.0,
                    clippedFraction = 0.15,
                    sampleCount = 2048,
                    stabilityStdDev = 4.0
                ),
                unit = "Hz",
                baseUncertainty = 1.0,
                targetSignalHz = null
            )
        )

        assertEquals(ConfidenceLevel.LOW, report.level)
        val actions = report.proposals.joinToString(" | ") { it.action.lowercase() }
        assertTrue("Expected clipping advice, got: $actions", actions.contains("quiet") || actions.contains("distance") || actions.contains("clip"))
        assertTrue("Expected calibration advice, got: $actions", actions.contains("calibrat"))
        assertTrue("Expected SNR/noise advice, got: $actions", actions.contains("noise") || actions.contains("snr"))
    }

    @Test
    fun `nyquist violation produces aliasing warning proposal`() {
        val report = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.EXPERIMENTAL,
                isCalibrated = true,
                sampleQuality = SampleQuality(
                    sampleRateHz = 100.0,
                    targetRateHz = 100.0,
                    jitterFraction = 0.03,
                    snrDb = 18.0,
                    clippedFraction = 0.0,
                    sampleCount = 200
                ),
                unit = "Hz",
                baseUncertainty = 1.0,
                targetSignalHz = 60.0 // above Nyquist 50 Hz!
            )
        )

        assertEquals(ConfidenceLevel.LOW, report.level)
        assertTrue(
            report.proposals.any { it.title.contains("Aliasing", ignoreCase = true) || it.action.contains("sample rate", ignoreCase = true) }
        )
    }

    @Test
    fun `experimental tier caps confidence even with clean samples`() {
        val report = UncertaintyEngine.evaluate(
            UncertaintyInput(
                tier = EvidenceTier.EXPERIMENTAL,
                isCalibrated = true,
                sampleQuality = SampleQuality(
                    sampleRateHz = 200.0,
                    targetRateHz = 100.0,
                    jitterFraction = 0.02,
                    snrDb = 30.0,
                    clippedFraction = 0.0,
                    sampleCount = 200
                ),
                unit = "g",
                baseUncertainty = 20.0
            )
        )

        assertTrue("Experimental tier should not claim HIGH confidence", report.level != ConfidenceLevel.HIGH)
    }
}
