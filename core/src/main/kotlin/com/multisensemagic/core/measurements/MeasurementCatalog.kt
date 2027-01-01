package com.multisensemagic.core.measurements

import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.MeasurementDescriptor

object MeasurementIds {
    const val TILT_ACCEL = "tilt_accel"
    const val AUDIO_FREQ = "audio_freq"
    const val SPEED = "speed"
    const val LIGHT = "light"
    const val MAGNETIC = "magnetic"
    const val SPRING_SCALE = "spring_scale"
}

/**
 * Central catalog of v1 defensible measurements plus the Phase 2 experimental preview.
 */
object MeasurementCatalog {
    val all: List<MeasurementDescriptor> = listOf(
        MeasurementDescriptor(
            id = MeasurementIds.TILT_ACCEL,
            title = "Tilt, Orientation & Acceleration",
            shortDescription = "Spirit level, inclination angle, gravity separation, and dynamic linear acceleration.",
            defaultTier = EvidenceTier.RELIABLE,
            sensorsUsed = "Accelerometer (+ Gyroscope when present)",
            permissions = emptyList(),
            limitations = "MEMS accelerometers drift slightly with temperature; strong vibrations blur static tilt angles.",
            setupSteps = listOf(
                "Lay the phone screen-up on a flat reference surface (desk or floor).",
                "Avoid bumping the table while zeroing the bias.",
                "Watch the bubble and linear-acceleration value settle near 0."
            ),
            calibrationPrompt = "Hold flat & still, then tap 'Zero Bias' to record X/Y offset and local gravity reference."
        ),
        MeasurementDescriptor(
            id = MeasurementIds.AUDIO_FREQ,
            title = "Audible Frequency & Hum",
            shortDescription = "Dominant pitch/tone using Hann-windowed FFT with sub-bin parabolic interpolation & SNR.",
            defaultTier = EvidenceTier.RELIABLE,
            sensorsUsed = "Microphone (PCM 16-bit mono)",
            permissions = listOf("RECORD_AUDIO"),
            limitations = "Best for steady single tones or transformer hum (40 Hz–5 kHz). Loud distortion clips peaks; noisy rooms lower SNR.",
            setupSteps = listOf(
                "Move to a quiet spot and point the bottom microphone toward the sound source.",
                "For 50/60 Hz mains hum, hold 10–30 cm from an appliance or charger (never touch bare wires).",
                "Keep a steady volume so waveform clipping stays at 0%."
            ),
            calibrationPrompt = "Capture a quiet room baseline or apply a known reference tone offset (optional)."
        ),
        MeasurementDescriptor(
            id = MeasurementIds.SPEED,
            title = "Approximate Speed",
            shortDescription = "GPS velocity outdoors, or Camera reference-width tracking estimate indoors.",
            defaultTier = EvidenceTier.RELIABLE,
            sensorsUsed = "GPS / LocationManager (or Camera2 gradient-centroid fallback)",
            permissions = listOf("ACCESS_FINE_LOCATION", "CAMERA (fallback)"),
            limitations = "GPS loses accuracy indoors, in canyons, and at walking speeds. Camera fallback assumes a flat sideways view and a known scene width.",
            setupSteps = listOf(
                "Outdoors: enable Location/GPS and keep a clear view of the sky.",
                "Indoors / fallback: switch to Camera mode, brace the phone still, and enter the approximate width of the moving scene in meters.",
                "Wait several readings for the stability spread to shrink."
            ),
            calibrationPrompt = "In Camera mode, calibrate the known horizontal scene width (in meters) at the subject's distance."
        ),
        MeasurementDescriptor(
            id = MeasurementIds.LIGHT,
            title = "Light Level (Illuminance)",
            shortDescription = "Hardware ambient-light lux meter, or Camera2 EV/ISO/shutter fallback estimate.",
            defaultTier = EvidenceTier.RELIABLE,
            sensorsUsed = "Ambient Light Sensor (TYPE_LIGHT) or Camera2 Exposure Estimate",
            permissions = listOf("CAMERA (fallback only)"),
            limitations = "Phone light sensors are directional (front bezel) and uncalibrated between models. Camera estimates depend on scene reflectance (~18% grey assumption).",
            setupSteps = listOf(
                "Ensure the top bezel sensor is uncovered and facing the light source.",
                "If your phone lacks TYPE_LIGHT or you want to compare, switch to Camera Estimate mode.",
                "Avoid pointing directly into the sun (saturates sensor)."
            ),
            calibrationPrompt = "Optional: enter a known lux reference (e.g., from a lux meter) to fit a correction scale."
        ),
        MeasurementDescriptor(
            id = MeasurementIds.MAGNETIC,
            title = "Magnetic-Field Changes",
            shortDescription = "Local anomaly detector using baseline subtraction on raw/uncalibrated magnetometer data.",
            defaultTier = EvidenceTier.RELIABLE,
            sensorsUsed = "Magnetometer (prefers TYPE_MAGNETIC_FIELD_UNCALIBRATED)",
            permissions = emptyList(),
            limitations = "Earth's field (~25–65 µT) varies with phone orientation. Standard twin-core AC cords cancel out live+neutral fields; most Android magnetometers cap at 50–100 Hz (Nyquist aliasing limits AC 50/60 Hz readings).",
            setupSteps = listOf(
                "Step away from speakers, laptops, and magnetic phone cases first.",
                "Keep the phone in the exact same orientation while sweeping slowly.",
                "Do not open electrical panels or expose the phone to bare wires."
            ),
            calibrationPrompt = "Hold still in a neutral spot and tap 'Capture Baseline' to subtract Earth's static field."
        ),
        MeasurementDescriptor(
            id = MeasurementIds.SPRING_SCALE,
            title = "Spring-Surface Mass Estimator",
            shortDescription = "Estimates mass from damped ring-down frequency shifts on soft foam using two-point calibration.",
            defaultTier = EvidenceTier.EXPERIMENTAL,
            sensorsUsed = "Accelerometer (fastest sample rate) + Ring-Down FFT",
            permissions = emptyList(),
            limitations = "Foam hysteresis, soft/decoupled objects, and ~100–400 Hz sample limits cause wide error bars (±15–35%). Rigidly coupled compact objects work best.",
            setupSteps = listOf(
                "Rest the phone flat on a uniform folded sponge, foam pad, or firm pillow.",
                "Tap or gently press down and release quickly to excite a clean vertical bounce.",
                "First calibrate unloaded (f0), then with a known weight (e.g. 500 g water bottle, f1), then test unknown objects."
            ),
            calibrationPrompt = "1) Measure unloaded bounce (f0). 2) Add a known mass (e.g. 500 g) and measure bounce (f1).",
            isExperimental = true,
            safetyWarning = "Never drop hard or heavy weights onto your phone display! Use gentle press-and-release or place the object softly on the side/foam."
        )
    )

    fun byId(id: String): MeasurementDescriptor = all.first { it.id == id }
}
