package com.multisensemagic.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.hardware.Sensor
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.multisensemagic.app.sensors.AudioSampleSource
import com.multisensemagic.app.sensors.CameraFallbackSource
import com.multisensemagic.app.sensors.DeviceSensorInventory
import com.multisensemagic.app.sensors.LightSensorSource
import com.multisensemagic.app.sensors.LocationSpeedSource
import com.multisensemagic.app.sensors.MagnetometerSource
import com.multisensemagic.app.sensors.MotionSensorSource
import com.multisensemagic.app.ui.BubbleLevelView
import com.multisensemagic.app.ui.LivePlotView
import com.multisensemagic.app.ui.SpectrumView
import com.multisensemagic.app.ui.ThemeHelper
import com.multisensemagic.core.dsp.Vec3
import com.multisensemagic.core.measurements.AudioFrequencyProcessor
import com.multisensemagic.core.measurements.ExperimentalScaleProcessor
import com.multisensemagic.core.measurements.LightProcessor
import com.multisensemagic.core.measurements.MagneticProcessor
import com.multisensemagic.core.measurements.MeasurementCatalog
import com.multisensemagic.core.measurements.MeasurementIds
import com.multisensemagic.core.measurements.SpeedProcessor
import com.multisensemagic.core.measurements.TiltAccelProcessor
import com.multisensemagic.core.model.ConfidenceLevel
import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.MeasurementDescriptor
import com.multisensemagic.core.model.MeasurementResult

class MeasurementActivity : Activity() {

    companion object {
        const val EXTRA_MEASUREMENT_ID = "measurement_id"
        private const val REQ_PERMS = 1001
    }

    private lateinit var descriptor: MeasurementDescriptor
    private lateinit var store: CalibrationPrefsStore

    // Core processors (pure Kotlin, zero Android deps)
    private lateinit var tiltProcessor: TiltAccelProcessor
    private lateinit var audioProcessor: AudioFrequencyProcessor
    private lateinit var speedProcessor: SpeedProcessor
    private lateinit var lightProcessor: LightProcessor
    private lateinit var magProcessor: MagneticProcessor
    private lateinit var springProcessor: ExperimentalScaleProcessor

    // Sensor sources
    private lateinit var motionSource: MotionSensorSource
    private lateinit var audioSource: AudioSampleSource
    private lateinit var lightSource: LightSensorSource
    private lateinit var magSource: MagnetometerSource
    private lateinit var gpsSource: LocationSpeedSource
    private lateinit var cameraSource: CameraFallbackSource

    // Mode flags
    private var useCameraFallbackForLight = false
    private var useCameraFallbackForSpeed = false
    private var isRunning = false
    private var lastUiUpdateMs = 0L

    // Spring-scale ring-down capture buffer
    private var springCaptureMode: SpringCaptureMode = SpringCaptureMode.NONE
    private val springBufferZ = ArrayList<Double>()
    private val springBufferTs = ArrayList<Long>()
    private var springRefMassGrams = 500.0

    private enum class SpringCaptureMode { NONE, BASELINE, REFERENCE, MEASURE }

    // UI references
    private lateinit var tierBadge: TextView
    private lateinit var methodText: TextView
    private lateinit var valueText: TextView
    private lateinit var statusText: TextView
    private lateinit var qualityText: TextView
    private lateinit var secondaryGrid: LinearLayout
    private lateinit var confidenceBadge: TextView
    private lateinit var confidenceSummary: TextView
    private lateinit var proposalsBox: LinearLayout
    private lateinit var toggleRunBtn: Button
    private lateinit var modeSwitchBtn: Button

    private var plotView: LivePlotView? = null
    private var bubbleView: BubbleLevelView? = null
    private var spectrumView: SpectrumView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val id = intent.getStringExtra(EXTRA_MEASUREMENT_ID) ?: MeasurementIds.TILT_ACCEL
        descriptor = MeasurementCatalog.byId(id)
        store = CalibrationPrefsStore(this)

        tiltProcessor = TiltAccelProcessor(store)
        audioProcessor = AudioFrequencyProcessor(store)
        speedProcessor = SpeedProcessor(store)
        lightProcessor = LightProcessor(store)
        magProcessor = MagneticProcessor(store)
        springProcessor = ExperimentalScaleProcessor(store)

        motionSource = MotionSensorSource(this)
        audioSource = AudioSampleSource()
        lightSource = LightSensorSource(this)
        magSource = MagnetometerSource(this)
        gpsSource = LocationSpeedSource(this)
        cameraSource = CameraFallbackSource(this)

        // Automatically select Camera fallback if hardware light sensor or GPS is missing
        if (descriptor.id == MeasurementIds.LIGHT && !lightSource.isAvailable()) {
            useCameraFallbackForLight = true
        }
        if (descriptor.id == MeasurementIds.SPEED && !DeviceSensorInventory.hasGps(this)) {
            useCameraFallbackForSpeed = true
        }

        buildUi()
        startActiveSourceIfPermitted()
    }

    override fun onPause() {
        super.onPause()
        stopAllSources()
    }

    override fun onResume() {
        super.onResume()
        if (!isRunning) {
            startActiveSourceIfPermitted()
        }
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(ThemeHelper.BG_DARK)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = ThemeHelper.dp(this@MeasurementActivity, 16)
            setPadding(pad, pad + ThemeHelper.dp(this@MeasurementActivity, 4), pad, pad * 2)
        }

        // Top nav bar
        val navRow = ThemeHelper.row(this).apply {
            addView(ThemeHelper.secondaryButton(this@MeasurementActivity, "← Lab") { finish() })
            addView(hSpacer(10))
            tierBadge = ThemeHelper.badge(this@MeasurementActivity, descriptor.defaultTier.displayName, tierColor(descriptor.defaultTier))
            addView(tierBadge)
            addView(View(this@MeasurementActivity).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            toggleRunBtn = ThemeHelper.secondaryButton(this@MeasurementActivity, "Pause") {
                if (isRunning) stopAllSources() else startActiveSourceIfPermitted()
            }
            addView(toggleRunBtn)
        }
        root.addView(navRow)
        root.addView(ThemeHelper.spacer(this, 10))

        // Title + active sensor metadata
        root.addView(ThemeHelper.title(this, descriptor.title, 21f))
        root.addView(ThemeHelper.spacer(this, 4))
        methodText = ThemeHelper.body(this, sensorHardwareSummary(), 12f, ThemeHelper.ACCENT_CYAN)
        root.addView(methodText)
        root.addView(ThemeHelper.spacer(this, 6))

        // Safety warning (for experimental scale etc.)
        descriptor.safetyWarning?.let { warning ->
            root.addView(
                ThemeHelper.card(this, ThemeHelper.CONF_LOW).apply {
                    addView(ThemeHelper.badge(this@MeasurementActivity, "Safety Warning", ThemeHelper.CONF_LOW))
                    addView(ThemeHelper.spacer(this@MeasurementActivity, 4))
                    addView(ThemeHelper.body(this@MeasurementActivity, warning, 12.5f, ThemeHelper.TEXT_PRIMARY))
                }
            )
        }

        // Live Result Card (Step 3)
        val liveCard = ThemeHelper.card(this).apply {
            val top = ThemeHelper.row(this@MeasurementActivity)
            valueText = TextView(this@MeasurementActivity).apply {
                text = "--"
                setTextColor(ThemeHelper.TEXT_PRIMARY)
                textSize = 36f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            top.addView(valueText)

            modeSwitchBtn = ThemeHelper.secondaryButton(this@MeasurementActivity, "") {
                switchMeasurementMode()
            }.apply { visibility = View.GONE }
            top.addView(modeSwitchBtn)
            addView(top)

            updateModeSwitchButton()

            statusText = ThemeHelper.body(this@MeasurementActivity, "Starting sensor...", 12.5f, ThemeHelper.TEXT_SECONDARY)
            addView(statusText)
            addView(ThemeHelper.spacer(this@MeasurementActivity, 10))

            // Custom Canvas visual based on measurement type
            val visHeight = ThemeHelper.dp(this@MeasurementActivity, 165)
            when (descriptor.id) {
                MeasurementIds.TILT_ACCEL -> {
                    bubbleView = BubbleLevelView(this@MeasurementActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, visHeight)
                    }
                    addView(bubbleView)
                }
                MeasurementIds.AUDIO_FREQ -> {
                    spectrumView = SpectrumView(this@MeasurementActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, visHeight)
                    }
                    addView(spectrumView)
                }
                else -> {
                    plotView = LivePlotView(this@MeasurementActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, visHeight)
                        configure(tierColor(descriptor.defaultTier), unitHint())
                    }
                    addView(plotView)
                }
            }

            addView(ThemeHelper.spacer(this@MeasurementActivity, 10))
            secondaryGrid = ThemeHelper.row(this@MeasurementActivity)
            addView(secondaryGrid)

            addView(ThemeHelper.spacer(this@MeasurementActivity, 8))
            qualityText = ThemeHelper.body(this@MeasurementActivity, "Sample quality: waiting...", 11.5f, ThemeHelper.TEXT_MUTED)
            addView(qualityText)
        }
        root.addView(liveCard)

        // Step 2: Calibration Card
        root.addView(ThemeHelper.sectionLabel(this, "Calibration & Controls"))
        root.addView(buildCalibrationCard())

        // Step 4: Confidence & Improvement Proposals Card
        root.addView(ThemeHelper.sectionLabel(this, "Confidence & How To Improve"))
        val confCard = ThemeHelper.card(this).apply {
            val head = ThemeHelper.row(this@MeasurementActivity)
            confidenceBadge = ThemeHelper.badge(this@MeasurementActivity, "Waiting", ThemeHelper.TEXT_MUTED)
            head.addView(confidenceBadge)
            head.addView(hSpacer(8))
            confidenceSummary = ThemeHelper.body(this@MeasurementActivity, "Collect samples to evaluate uncertainty.", 12.5f, ThemeHelper.TEXT_PRIMARY)
            head.addView(confidenceSummary)
            addView(head)
            addView(ThemeHelper.spacer(this@MeasurementActivity, 8))
            proposalsBox = LinearLayout(this@MeasurementActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            addView(proposalsBox)
        }
        root.addView(confCard)

        // Step 1: Guided Setup, Permissions & Hardware Limits Card
        root.addView(ThemeHelper.sectionLabel(this, "Guided Setup & Limitations"))
        root.addView(
            ThemeHelper.card(this).apply {
                descriptor.setupSteps.forEachIndexed { idx, step ->
                    addView(ThemeHelper.body(this@MeasurementActivity, "${idx + 1}. $step", 12.5f, ThemeHelper.TEXT_PRIMARY))
                    addView(ThemeHelper.spacer(this@MeasurementActivity, 3))
                }
                addView(ThemeHelper.spacer(this@MeasurementActivity, 6))
                val permsStr = if (descriptor.permissions.isEmpty()) "None required" else descriptor.permissions.joinToString(", ")
                addView(ThemeHelper.body(this@MeasurementActivity, "Permissions: $permsStr", 11.5f, ThemeHelper.TEXT_MUTED))
                addView(ThemeHelper.spacer(this@MeasurementActivity, 4))
                addView(ThemeHelper.body(this@MeasurementActivity, "Limitations: ${descriptor.limitations}", 11.5f, ThemeHelper.TEXT_MUTED))
            }
        )

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun buildCalibrationCard(): LinearLayout {
        return ThemeHelper.card(this).apply {
            addView(ThemeHelper.body(this@MeasurementActivity, descriptor.calibrationPrompt, 12.5f))
            addView(ThemeHelper.spacer(this@MeasurementActivity, 8))

            when (descriptor.id) {
                MeasurementIds.TILT_ACCEL -> {
                    val row = ThemeHelper.row(this@MeasurementActivity)
                    row.addView(
                        ThemeHelper.primaryButton(this@MeasurementActivity, "Zero Bias") {
                            val ok = tiltProcessor.calibrateZero()
                            toast(if (ok) "Flat zero bias saved." else "Wait for a few samples first.")
                        },
                        weightParam()
                    )
                    row.addView(hSpacer(8))
                    row.addView(
                        ThemeHelper.secondaryButton(this@MeasurementActivity, "Reset") {
                            tiltProcessor.clearCalibration()
                            toast("Bias calibration cleared.")
                        }
                    )
                    addView(row)
                }

                MeasurementIds.AUDIO_FREQ -> {
                    addView(
                        ThemeHelper.primaryButton(this@MeasurementActivity, "Capture Quiet Baseline") {
                            val ok = audioProcessor.captureQuietBaseline()
                            toast(if (ok) "Quiet noise floor captured." else "Waiting for audio frame...")
                        }
                    )
                }

                MeasurementIds.MAGNETIC -> {
                    val row = ThemeHelper.row(this@MeasurementActivity)
                    row.addView(
                        ThemeHelper.primaryButton(this@MeasurementActivity, "Capture Baseline") {
                            val ok = magProcessor.captureBaseline()
                            toast(if (ok) "Baseline field subtracted." else "Hold still until samples arrive.")
                        },
                        weightParam()
                    )
                    row.addView(hSpacer(8))
                    row.addView(
                        ThemeHelper.secondaryButton(this@MeasurementActivity, "Clear") {
                            magProcessor.clearBaseline()
                            toast("Baseline cleared.")
                        }
                    )
                    addView(row)
                }

                MeasurementIds.LIGHT -> {
                    val row = ThemeHelper.row(this@MeasurementActivity)
                    val input = numberInput("Known lux (e.g. 300)")
                    row.addView(input, weightParam())
                    row.addView(hSpacer(8))
                    row.addView(
                        ThemeHelper.primaryButton(this@MeasurementActivity, "Calibrate") {
                            val known = input.text.toString().toDoubleOrNull()
                            if (known == null || known <= 0.0) {
                                toast("Enter a positive lux value.")
                            } else {
                                val ok = lightProcessor.calibrateWithReferenceLux(known)
                                toast(if (ok) "Saved reference calibration." else "Wait for a live lux reading first.")
                            }
                        }
                    )
                    row.addView(hSpacer(6))
                    row.addView(
                        ThemeHelper.secondaryButton(this@MeasurementActivity, "Clear") {
                            lightProcessor.clearCalibration()
                            toast("Light calibration cleared.")
                        }
                    )
                    addView(row)
                }

                MeasurementIds.SPEED -> {
                    val row = ThemeHelper.row(this@MeasurementActivity)
                    val input = numberInput("Scene width m (${"%.1f".format(speedProcessor.referenceWidthMeters)})")
                    row.addView(input, weightParam())
                    row.addView(hSpacer(8))
                    row.addView(
                        ThemeHelper.primaryButton(this@MeasurementActivity, "Set Ref Width") {
                            val m = input.text.toString().toDoubleOrNull()
                            if (m != null && m in 0.2..500.0) {
                                speedProcessor.setReferenceWidth(m)
                                toast("Camera reference width set to $m m.")
                            } else {
                                toast("Enter scene width in meters (0.2–500).")
                            }
                        }
                    )
                    addView(row)
                }

                MeasurementIds.SPRING_SCALE -> {
                    val refInput = numberInput("Known mass g (default 500)")
                    addView(refInput)
                    addView(ThemeHelper.spacer(this@MeasurementActivity, 8))

                    val r1 = ThemeHelper.row(this@MeasurementActivity)
                    r1.addView(
                        ThemeHelper.secondaryButton(this@MeasurementActivity, "1. Capture f0 (Empty)") {
                            beginSpringCapture(SpringCaptureMode.BASELINE)
                        },
                        weightParam()
                    )
                    r1.addView(hSpacer(6))
                    r1.addView(
                        ThemeHelper.secondaryButton(this@MeasurementActivity, "2. Capture f1 (Ref)") {
                            springRefMassGrams = refInput.text.toString().toDoubleOrNull()?.takeIf { it > 1.0 } ?: 500.0
                            beginSpringCapture(SpringCaptureMode.REFERENCE)
                        },
                        weightParam()
                    )
                    addView(r1)
                    addView(ThemeHelper.spacer(this@MeasurementActivity, 8))

                    val r2 = ThemeHelper.row(this@MeasurementActivity)
                    r2.addView(
                        ThemeHelper.primaryButton(this@MeasurementActivity, "3. Bounce & Estimate Mass", ThemeHelper.TIER_EXPERIMENTAL) {
                            beginSpringCapture(SpringCaptureMode.MEASURE)
                        },
                        weightParam()
                    )
                    r2.addView(hSpacer(8))
                    r2.addView(
                        ThemeHelper.secondaryButton(this@MeasurementActivity, "Reset") {
                            springProcessor.clearCalibration()
                            toast("Spring calibration cleared.")
                        }
                    )
                    addView(r2)
                }
            }
        }
    }

    private fun beginSpringCapture(mode: SpringCaptureMode) {
        springBufferZ.clear()
        springBufferTs.clear()
        springCaptureMode = mode
        val label = when (mode) {
            SpringCaptureMode.BASELINE -> "Press gently & release phone alone (capturing 2.5 s)..."
            SpringCaptureMode.REFERENCE -> "Press gently & release WITH ${"%.0f".format(springRefMassGrams)} g mass (2.5 s)..."
            SpringCaptureMode.MEASURE -> "Press gently & release WITH unknown mass (2.5 s)..."
            SpringCaptureMode.NONE -> ""
        }
        statusText.text = label
        toast(label)
    }

    private fun updateModeSwitchButton() {
        when (descriptor.id) {
            MeasurementIds.LIGHT -> {
                modeSwitchBtn.visibility = View.VISIBLE
                modeSwitchBtn.text = if (useCameraFallbackForLight) "Use Lux Sensor" else "Use Camera Est."
            }
            MeasurementIds.SPEED -> {
                modeSwitchBtn.visibility = View.VISIBLE
                modeSwitchBtn.text = if (useCameraFallbackForSpeed) "Use GPS" else "Use Camera Est."
            }
            else -> modeSwitchBtn.visibility = View.GONE
        }
    }

    private fun switchMeasurementMode() {
        stopAllSources()
        when (descriptor.id) {
            MeasurementIds.LIGHT -> useCameraFallbackForLight = !useCameraFallbackForLight
            MeasurementIds.SPEED -> useCameraFallbackForSpeed = !useCameraFallbackForSpeed
        }
        plotView?.clear()
        updateModeSwitchButton()
        methodText.text = sensorHardwareSummary()
        startActiveSourceIfPermitted()
    }

    private fun requiredRuntimePermissions(): Array<String> = when (descriptor.id) {
        MeasurementIds.AUDIO_FREQ -> arrayOf(Manifest.permission.RECORD_AUDIO)
        MeasurementIds.LIGHT -> if (useCameraFallbackForLight) arrayOf(Manifest.permission.CAMERA) else emptyArray()
        MeasurementIds.SPEED -> if (useCameraFallbackForSpeed) arrayOf(Manifest.permission.CAMERA) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        else -> emptyArray()
    }

    private fun startActiveSourceIfPermitted() {
        val needed = requiredRuntimePermissions()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && needed.isNotEmpty()) {
            val missing = needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) {
                statusText.text = "Permission required: ${missing.joinToString()}"
                requestPermissions(missing.toTypedArray(), REQ_PERMS)
                return
            }
        }
        startActiveSource()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMS) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                startActiveSource()
            } else {
                statusText.text = "Permission denied. Grant access in system settings to run this sensor."
                toggleRunBtn.text = "Retry"
            }
        }
    }

    private fun startActiveSource() {
        stopAllSources()
        var started = false

        when (descriptor.id) {
            MeasurementIds.TILT_ACCEL -> {
                started = motionSource.start(
                    fastest = false,
                    onAccelSample = { x, y, z, ts ->
                        tiltProcessor.addSample(Vec3(x, y, z), ts)
                        val res = tiltProcessor.processCurrent()
                        throttledUiUpdate(res) {
                            bubbleView?.updateAngles(tiltProcessor.lastPitch(), tiltProcessor.lastRoll())
                        }
                    }
                )
            }

            MeasurementIds.SPRING_SCALE -> {
                started = motionSource.start(
                    fastest = true,
                    onAccelSample = { _, _, z, ts ->
                        plotView?.pushValue(z)
                        if (springCaptureMode != SpringCaptureMode.NONE) {
                            springBufferZ.add(z)
                            springBufferTs.add(ts)
                            if (springBufferTs.size > 10 && (springBufferTs.last() - springBufferTs.first()) >= 2_500_000_000L) {
                                val data = springBufferZ.toDoubleArray()
                                val dtSec = (springBufferTs.last() - springBufferTs.first()) / 1_000_000_000.0
                                val sr = if (dtSec > 0.0) data.size / dtSec else 100.0
                                val mode = springCaptureMode
                                springCaptureMode = SpringCaptureMode.NONE
                                runOnUiThread {
                                    when (mode) {
                                        SpringCaptureMode.BASELINE -> {
                                            val f0 = springProcessor.captureBaseline(data, sr)
                                            toast(if (f0 != null) "Captured f0 = ${"%.2f".format(f0)} Hz" else "Bounce too weak—try again.")
                                            statusText.text = if (f0 != null) "Step 1 done: f0 = ${"%.2f".format(f0)} Hz. Now add known mass & tap step 2." else "Weak bounce — press & release cleanly."
                                        }
                                        SpringCaptureMode.REFERENCE -> {
                                            val f1 = springProcessor.captureReference(data, sr, springRefMassGrams)
                                            toast(if (f1 != null) "Captured f1 = ${"%.2f".format(f1)} Hz (${"%.0f".format(springRefMassGrams)} g)" else "Need f1 < f0. Try heavier ref mass.")
                                            statusText.text = if (f1 != null) "Calibrated! Now place unknown mass & tap step 3." else "Reference capture invalid (f1 must be lower than f0)."
                                        }
                                        SpringCaptureMode.MEASURE -> {
                                            val res = springProcessor.estimateMass(data, sr)
                                            renderResult(res)
                                        }
                                        SpringCaptureMode.NONE -> Unit
                                    }
                                }
                            }
                        }
                    }
                )
            }

            MeasurementIds.AUDIO_FREQ -> {
                started = audioSource.start(
                    frameSize = 4096,
                    onFrame = { samples, sr ->
                        val res = audioProcessor.processPcmFrame(samples, sr)
                        val spec = audioProcessor.lastSpectrum()
                        runOnUiThread {
                            renderResult(res)
                            if (spec != null) {
                                spectrumView?.updateSpectrum(spec.spectrumMagnitudes, spec.displayMaxHz, spec.peakFrequencyHz)
                            }
                        }
                    },
                    onError = { err -> runOnUiThread { statusText.text = err } }
                )
            }

            MeasurementIds.LIGHT -> {
                if (useCameraFallbackForLight) {
                    started = cameraSource.start(
                        onLightFrame = { frame ->
                            val res = lightProcessor.processCameraExposure(frame.meanLuma, frame.aperture, frame.exposureTimeSec, frame.iso)
                            throttledUiUpdate(res) { plotView?.pushValue(res.value) }
                        },
                        onError = { err -> runOnUiThread { statusText.text = err } }
                    )
                } else {
                    started = lightSource.start { lux, ts ->
                        val res = lightProcessor.processHardwareLux(lux, ts)
                        throttledUiUpdate(res) { plotView?.pushValue(res.value) }
                    }
                }
            }

            MeasurementIds.SPEED -> {
                if (useCameraFallbackForSpeed) {
                    started = cameraSource.start(
                        onShiftFrame = { frame ->
                            val res = speedProcessor.processCameraShiftSpeed(frame.normalizedHorizontalShift, frame.deltaTimeSec)
                            throttledUiUpdate(res) { plotView?.pushValue(res.value) }
                        },
                        onError = { err -> runOnUiThread { statusText.text = err } }
                    )
                } else {
                    started = gpsSource.start(
                        onSpeed = { mps, acc, ts, provider ->
                            val res = speedProcessor.processGpsSpeed(mps, acc, ts, provider)
                            throttledUiUpdate(res) { plotView?.pushValue(res.value) }
                        },
                        onError = { err -> runOnUiThread { statusText.text = err } }
                    )
                }
            }

            MeasurementIds.MAGNETIC -> {
                started = magSource.start { x, y, z, ts, uncal ->
                    magProcessor.addSample(Vec3(x, y, z), ts, uncal)
                    val res = magProcessor.processCurrent()
                    throttledUiUpdate(res) { plotView?.pushValue(res.value) }
                }
            }
        }

        isRunning = started
        toggleRunBtn.text = if (started) "Pause" else "Start"
        if (!started && descriptor.id == MeasurementIds.MAGNETIC) {
            statusText.text = "No magnetometer detected on this device."
        }
    }

    private fun stopAllSources() {
        isRunning = false
        motionSource.stop()
        audioSource.stop()
        lightSource.stop()
        magSource.stop()
        gpsSource.stop()
        cameraSource.stop()
        if (::toggleRunBtn.isInitialized) toggleRunBtn.text = "Start"
    }

    private fun throttledUiUpdate(result: MeasurementResult, extra: () -> Unit) {
        val now = System.currentTimeMillis()
        if (now - lastUiUpdateMs < 90L) return
        lastUiUpdateMs = now
        runOnUiThread {
            renderResult(result)
            extra()
        }
    }

    private fun renderResult(res: MeasurementResult) {
        val tc = tierColor(res.tier)
        tierBadge.text = res.tier.displayName.uppercase()
        tierBadge.setTextColor(tc)
        valueText.text = res.formattedValue
        statusText.text = "${res.activeMethod}\n${res.statusNote}"

        val q = res.sampleQuality
        val qParts = ArrayList<String>()
        if (q.sampleRateHz > 0.0) qParts.add("${"%.1f".format(q.sampleRateHz)} Hz")
        qParts.add("n=${q.sampleCount}")
        if (q.snrDb > 0.0) qParts.add("SNR ${"%.1f".format(q.snrDb)} dB")
        if (q.clippedFraction > 0.0) qParts.add("clip ${"%.0f".format(q.clippedFraction * 100)}%")
        if (q.isSaturated) qParts.add("SATURATED")
        qualityText.text = "Sample quality: " + qParts.joinToString(" • ")

        // Secondary metric chips
        secondaryGrid.removeAllViews()
        res.secondaryMetrics.forEachIndexed { idx, m ->
            if (idx > 0) secondaryGrid.addView(hSpacer(6))
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ThemeHelper.roundedBg(ThemeHelper.BG_ELEVATED, 8, this@MeasurementActivity, ThemeHelper.BORDER, 1)
                val p = ThemeHelper.dp(this@MeasurementActivity, 7)
                setPadding(p, p, p, p)
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(ThemeHelper.body(this@MeasurementActivity, m.label, 10.5f, ThemeHelper.TEXT_MUTED))
                addView(ThemeHelper.title(this@MeasurementActivity, m.value, 12.5f))
            }
            secondaryGrid.addView(chip)
        }

        // Confidence badge + actionable proposals
        val conf = res.confidence
        val cc = when (conf.level) {
            ConfidenceLevel.HIGH -> ThemeHelper.CONF_HIGH
            ConfidenceLevel.MEDIUM -> ThemeHelper.CONF_MEDIUM
            ConfidenceLevel.LOW -> ThemeHelper.CONF_LOW
        }
        confidenceBadge.text = conf.level.label.uppercase()
        confidenceBadge.setTextColor(cc)
        confidenceSummary.text = conf.summary

        proposalsBox.removeAllViews()
        conf.proposals.forEach { prop ->
            val line = ThemeHelper.body(
                this,
                "• ${prop.title}: ${prop.action} (${prop.expectedImpact})",
                12f,
                ThemeHelper.TEXT_SECONDARY
            )
            proposalsBox.addView(line)
            proposalsBox.addView(ThemeHelper.spacer(this, 4))
        }
    }

    private fun sensorHardwareSummary(): String = when (descriptor.id) {
        MeasurementIds.TILT_ACCEL -> motionSource.describe()
        MeasurementIds.SPRING_SCALE -> DeviceSensorInventory.sensorLimitSummary(this, Sensor.TYPE_ACCELEROMETER, "No accelerometer")
        MeasurementIds.AUDIO_FREQ -> "Microphone PCM 16-bit mono (48 / 44.1 / 16 kHz auto-select)"
        MeasurementIds.LIGHT -> if (useCameraFallbackForLight) "Camera2 exposure metadata estimate (fallback)" else lightSource.describe()
        MeasurementIds.SPEED -> if (useCameraFallbackForSpeed) "Camera2 horizontal centroid shift (ref ${"%.1f".format(speedProcessor.referenceWidthMeters)} m)" else "Android LocationManager GPS / Network speed"
        MeasurementIds.MAGNETIC -> magSource.describe()
        else -> descriptor.sensorsUsed
    }

    private fun unitHint(): String = when (descriptor.id) {
        MeasurementIds.LIGHT -> "lx"
        MeasurementIds.SPEED -> "km/h"
        MeasurementIds.MAGNETIC -> "µT"
        MeasurementIds.SPRING_SCALE -> "m/s²"
        else -> ""
    }

    private fun tierColor(tier: EvidenceTier): Int = when (tier) {
        EvidenceTier.RELIABLE -> ThemeHelper.TIER_RELIABLE
        EvidenceTier.ESTIMATE -> ThemeHelper.TIER_ESTIMATE
        EvidenceTier.EXPERIMENTAL -> ThemeHelper.TIER_EXPERIMENTAL
    }

    private fun numberInput(hintText: String): EditText = EditText(this).apply {
        hint = hintText
        setHintTextColor(ThemeHelper.TEXT_MUTED)
        setTextColor(ThemeHelper.TEXT_PRIMARY)
        textSize = 13.5f
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        background = ThemeHelper.roundedBg(ThemeHelper.BG_ELEVATED, 8, this@MeasurementActivity, ThemeHelper.BORDER, 1)
        val p = ThemeHelper.dp(this@MeasurementActivity, 10)
        setPadding(p, p, p, p)
    }

    private fun weightParam(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

    private fun hSpacer(dp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ThemeHelper.dp(this@MeasurementActivity, dp), 1)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
