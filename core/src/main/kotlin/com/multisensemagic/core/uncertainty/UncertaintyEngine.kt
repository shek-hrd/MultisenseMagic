package com.multisensemagic.core.uncertainty

import com.multisensemagic.core.model.ConfidenceLevel
import com.multisensemagic.core.model.ConfidenceProposal
import com.multisensemagic.core.model.ConfidenceReport
import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.SampleQuality
import kotlin.math.max

data class UncertaintyInput(
    val tier: EvidenceTier,
    val isCalibrated: Boolean,
    val sampleQuality: SampleQuality,
    val unit: String,
    val baseUncertainty: Double,
    val targetSignalHz: Double? = null
)

/**
 * Evaluates a real error budget from sample quality diagnostics and proposes
 * concrete next steps to raise measurement confidence.
 */
object UncertaintyEngine {

    fun evaluate(input: UncertaintyInput): ConfidenceReport {
        val q = input.sampleQuality
        val proposals = ArrayList<ConfidenceProposal>()
        var score = when (input.tier) {
            EvidenceTier.RELIABLE -> 92.0
            EvidenceTier.ESTIMATE -> 70.0
            EvidenceTier.EXPERIMENTAL -> 54.0
        }
        var multiplier = 1.0

        // 1. Calibration status
        if (!input.isCalibrated) {
            score -= 18.0
            multiplier *= 1.9
            proposals.add(
                ConfidenceProposal(
                    title = "Not calibrated yet",
                    action = "Run the calibration step to remove device offset/bias before trusting values.",
                    expectedImpact = "Removes systematic zero error"
                )
            )
        }

        // 2. Nyquist aliasing check
        if (input.targetSignalHz != null && q.sampleRateHz > 0.0 && input.targetSignalHz >= q.sampleRateHz / 2.0) {
            score -= 35.0
            multiplier *= 3.0
            proposals.add(
                ConfidenceProposal(
                    title = "Aliasing risk (above Nyquist limit)",
                    action = "Target ${"%.0f".format(input.targetSignalHz)} Hz exceeds half the ${"%.0f".format(q.sampleRateHz)} Hz sample rate. Switch to a higher sample rate sensor (e.g., mic or camera flicker).",
                    expectedImpact = "Prevents false frequency folding"
                )
            )
        }

        // 3. Clipping / saturation
        if (q.clippedFraction > 0.02 || q.isSaturated) {
            score -= 26.0
            multiplier *= 2.4
            proposals.add(
                ConfidenceProposal(
                    title = if (q.isSaturated) "Sensor saturated" else "Signal clipping detected",
                    action = "Increase distance from the source or test in a quieter/dimmer condition so peaks stop clipping.",
                    expectedImpact = "Restores true waveform & peak ratio"
                )
            )
        }

        // 4. Signal-to-Noise Ratio (when applicable)
        if (q.snrDb in 0.001..12.0) {
            score -= 18.0
            multiplier *= 1.8
            proposals.add(
                ConfidenceProposal(
                    title = "Low signal-to-noise ratio (SNR ${"%.1f".format(q.snrDb)} dB)",
                    action = "Reduce background noise, move closer to the target, or average multiple readings.",
                    expectedImpact = "Sharper peak & tighter error bar"
                )
            )
        }

        // 5. Sample rate jitter
        if (q.jitterFraction > 0.12) {
            score -= 10.0
            multiplier *= 1.35
            proposals.add(
                ConfidenceProposal(
                    title = "Irregular sample timing",
                    action = "Close heavy background apps or collect a slightly longer window to stabilize timing.",
                    expectedImpact = "Lower frequency/drift variance"
                )
            )
        }

        // 6. Few samples
        if (q.sampleCount < 10) {
            score -= 12.0
            multiplier *= 1.4
            proposals.add(
                ConfidenceProposal(
                    title = "Small sample count",
                    action = "Hold steady and wait for more samples before recording the result.",
                    expectedImpact = "Reduces random noise"
                )
            )
        }

        // 7. Motion / spread warning
        if (q.stabilityStdDev > max(input.baseUncertainty * 2.5, 1e-6)) {
            score -= 10.0
            multiplier *= 1.3
            proposals.add(
                ConfidenceProposal(
                    title = "Reading is still fluctuating",
                    action = "Rest the phone on a solid surface and hold still for 2 seconds.",
                    expectedImpact = "Narrows confidence interval"
                )
            )
        }

        // 8. Experimental caveat reminder
        if (input.tier == EvidenceTier.EXPERIMENTAL && proposals.isEmpty()) {
            proposals.add(
                ConfidenceProposal(
                    title = "Experimental physics limit",
                    action = "Average 3 repeated trials and cross-check with a known reference object.",
                    expectedImpact = "Validates nonlinear surface/coupling behavior"
                )
            )
        }

        score = score.coerceIn(5.0, 98.0)
        val level = when {
            input.tier == EvidenceTier.EXPERIMENTAL -> if (score >= 45.0) ConfidenceLevel.MEDIUM else ConfidenceLevel.LOW
            score >= 76.0 -> ConfidenceLevel.HIGH
            score >= 48.0 -> ConfidenceLevel.MEDIUM
            else -> ConfidenceLevel.LOW
        }

        val uncertainty = (input.baseUncertainty * multiplier + q.stabilityStdDev * 0.5).coerceAtLeast(input.baseUncertainty * 0.5)
        val summary = when (level) {
            ConfidenceLevel.HIGH -> "Good conditions (±${"%.2f".format(uncertainty)} ${input.unit})."
            ConfidenceLevel.MEDIUM -> "Usable with caution (±${"%.2f".format(uncertainty)} ${input.unit})."
            ConfidenceLevel.LOW -> "Treat as rough indication only (±${"%.2f".format(uncertainty)} ${input.unit})."
        }

        if (proposals.isEmpty()) {
            proposals.add(
                ConfidenceProposal(
                    title = "Signal looks clean",
                    action = "Optionally verify against a known reference to measure your phone's real residual error.",
                    expectedImpact = "Refines per-device calibration"
                )
            )
        }

        return ConfidenceReport(
            level = level,
            score = score,
            uncertaintyPlusMinus = uncertainty,
            unit = input.unit,
            summary = summary,
            proposals = proposals
        )
    }
}
