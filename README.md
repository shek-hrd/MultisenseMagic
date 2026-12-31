# MultisenseMagic

An evidence-driven Android smartphone measurement lab built with **minimal requirements**, **maximum Samsung Galaxy compatibility (Android 5.0 / API 21 → Android 14/15/16, targetSdk 34)**, **zero third-party runtime dependencies**, and **test-driven development (TDD)**.

## Architecture

The codebase cleanly separates hardware access, signal processing, calibration, uncertainty budgeting, and presentation:

```
MultisenseMagic/
├── core/   # Pure Kotlin/JVM library — ZERO Android dependencies
│   ├── model/         # EvidenceTier, SampleQuality, ConfidenceReport, MeasurementResult
│   ├── dsp/           # SignalMath, radix-2 Cooley-Tukey FFT, Hann window, RingDownAnalyzer
│   ├── calibration/   # Bias/Offset/Scale, Welford RunningStatsRefiner, LinearLeastSquaresFitter, TwoPointSpringCalibration
│   ├── uncertainty/   # Error-budget calculator, Nyquist aliasing, clipping, SNR, actionable proposals
│   └── measurements/  # 5 core v1 processors + Experimental Spring-Scale processor
└── app/    # Native Android UI (minSdk 21, targetSdk 35, pure platform Views + Canvas)
    ├── sensors/       # Device inventory, Motion, AudioRecord PCM, Light, Uncalibrated Mag, GPS, Camera2 fallback
    ├── ui/            # Dark scientific-lab theme helpers + LivePlotView, BubbleLevelView, SpectrumView
    └── *.kt           # MainActivity, MeasurementActivity (4-step workflow), SensorInventoryActivity, CalibrationPrefsStore
```

## Included Measurements

| Measurement | Tier | Physical Sensor / Method |
| :--- | :--- | :--- |
| **Tilt, Orientation & Acceleration** | `Reliable` | Accelerometer (+ gyro note) gravity separation & zero-bias calibration |
| **Audible Frequency & Hum** | `Reliable` | Microphone PCM + Hann FFT + parabolic peak interpolation + SNR/clipping + 50/60 Hz hum hint |
| **Approximate Speed** | `Reliable` / `Estimate` | GPS (`LocationManager`) velocity, or Camera2 horizontal gradient-centroid shift with known scene width |
| **Light Level (Illuminance)** | `Reliable` / `Estimate` | Hardware `TYPE_LIGHT` sensor, or Camera2 EV/ISO/shutter fallback estimate with known-lux calibration |
| **Magnetic-Field Changes** | `Reliable` | Prefers `TYPE_MAGNETIC_FIELD_UNCALIBRATED` baseline subtraction + Nyquist aliasing note |
| **Spring-Surface Mass Estimator** | `Experimental` | Two-point modal ring-down frequency shift on foam/sponge (with strict safety warning) |

Every screen displays the **Evidence Tier**, **active sensor/method**, **required permissions**, **device limitations**, **units**, **sample quality (Hz, sample count, SNR, clipping/saturation)**, **plain-language confidence indicator**, and **actionable confidence-improvement proposals**.

## Compatibility

- **Minimum Android version:** API 21 (Android 5.0 Lollipop) — tested to compile cleanly against API 35 (`targetSdk 35`).
- **No Google Play Services, no AndroidX, no Compose, no third-party DSP/charting libraries.**
- Runtime permissions (`RECORD_AUDIO`, `CAMERA`, `ACCESS_FINE_LOCATION`) are requested only when opening a measurement that requires them (API 23+).
- Optional `<uses-feature android:required="false">` declarations keep installation open across Samsung Galaxy S/A/Note/Ultra/Tab hardware variations.

## Test & Build Commands

Run pure-Kotlin core unit tests (TDD suite):
```bash
gradle :core:test
```

Build the debuggable APK:
```bash
gradle :app:assembleDebug
```

Output debug APK:
```
app/build/outputs/apk/debug/app-debug.apk
```

## Planned Phase 2 Experiments
- Fulcrum / seesaw tilt balance scale (`Estimate`)
- Mains 50/60 Hz lamp flicker via Camera rolling shutter (`Estimate`)
- Relative AC current load detector with single-conductor caveat (`Experimental`)
- Acoustic chirp echo distance & Doppler hand speed
- Vibration / motor RPM FFT & calibration mini-games (Bubble Balance, Hum Hunter, Spring-Tapper)
