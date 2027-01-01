package com.multisensemagic.core.model

enum class EvidenceTier(val displayName: String, val summary: String) {
    RELIABLE("Reliable", "Direct physical sensor reading within typical device tolerance."),
    ESTIMATE("Estimate", "Derived using a physical model, proxy, or fallback sensor with stated assumptions."),
    EXPERIMENTAL("Experimental", "Indirect multi-sensor trick sensitive to setup, surface, and hardware limits.")
}

enum class ConfidenceLevel(val label: String) {
    HIGH("High confidence"),
    MEDIUM("Moderate confidence"),
    LOW("Low confidence")
}

data class SecondaryMetric(
    val label: String,
    val value: String
)

data class SampleQuality(
    val sampleRateHz: Double = 0.0,
    val targetRateHz: Double = 0.0,
    val jitterFraction: Double = 0.0,
    val snrDb: Double = 0.0,
    val clippedFraction: Double = 0.0,
    val sampleCount: Int = 0,
    val stabilityStdDev: Double = 0.0,
    val isSaturated: Boolean = false
)

data class ConfidenceProposal(
    val title: String,
    val action: String,
    val expectedImpact: String
)

data class ConfidenceReport(
    val level: ConfidenceLevel,
    val score: Double,
    val uncertaintyPlusMinus: Double,
    val unit: String,
    val summary: String,
    val proposals: List<ConfidenceProposal>
)

data class MeasurementResult(
    val measurementId: String,
    val title: String,
    val tier: EvidenceTier,
    val activeMethod: String,
    val value: Double,
    val formattedValue: String,
    val unit: String,
    val sampleQuality: SampleQuality,
    val confidence: ConfidenceReport,
    val secondaryMetrics: List<SecondaryMetric> = emptyList(),
    val statusNote: String = ""
)

data class MeasurementDescriptor(
    val id: String,
    val title: String,
    val shortDescription: String,
    val defaultTier: EvidenceTier,
    val sensorsUsed: String,
    val permissions: List<String>,
    val limitations: String,
    val setupSteps: List<String>,
    val calibrationPrompt: String,
    val isExperimental: Boolean = false,
    val safetyWarning: String? = null
)
