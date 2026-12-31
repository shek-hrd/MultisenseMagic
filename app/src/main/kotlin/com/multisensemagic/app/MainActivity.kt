package com.multisensemagic.app

import android.app.Activity
import android.content.Intent
import android.hardware.Sensor
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import com.multisensemagic.app.sensors.DeviceSensorInventory
import com.multisensemagic.app.ui.ThemeHelper
import com.multisensemagic.core.measurements.MeasurementCatalog
import com.multisensemagic.core.measurements.MeasurementIds
import com.multisensemagic.core.model.EvidenceTier
import com.multisensemagic.core.model.MeasurementDescriptor

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(ThemeHelper.BG_DARK)
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = ThemeHelper.dp(this@MainActivity, 16)
            setPadding(pad, pad + ThemeHelper.dp(this@MainActivity, 8), pad, pad * 2)
        }

        // Header
        root.addView(ThemeHelper.title(this, "MultisenseMagic", 24f))
        root.addView(ThemeHelper.spacer(this, 4))
        root.addView(
            ThemeHelper.body(
                this,
                "Evidence-driven smartphone measurement lab. Every reading shows its sensor source, sample quality, and honest uncertainty.",
                13.5f
            )
        )
        root.addView(ThemeHelper.spacer(this, 12))

        // Device compatibility banner + sensor inventory shortcut
        val sensorCount = DeviceSensorInventory.listSensors(this).size
        val devCard = ThemeHelper.card(this).apply {
            val row = ThemeHelper.row(this@MainActivity)
            val infoCol = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(ThemeHelper.title(this@MainActivity, "Device Sensor Lab", 14.5f))
                addView(ThemeHelper.body(this@MainActivity, "${DeviceSensorInventory.deviceSummary()}\n$sensorCount motion/env sensors detected", 12f))
            }
            row.addView(infoCol)
            row.addView(
                ThemeHelper.secondaryButton(this@MainActivity, "Inspect") {
                    startActivity(Intent(this@MainActivity, SensorInventoryActivity::class.java))
                }
            )
            addView(row)
        }
        root.addView(devCard)

        // Evidence Tier Legend
        val legendRow = ThemeHelper.row(this).apply {
            gravity = Gravity.START
            addView(ThemeHelper.badge(this@MainActivity, "Reliable", ThemeHelper.TIER_RELIABLE))
            addView(ThemeHelper.spacerHorizontal(this@MainActivity, 8))
            addView(ThemeHelper.badge(this@MainActivity, "Estimate", ThemeHelper.TIER_ESTIMATE))
            addView(ThemeHelper.spacerHorizontal(this@MainActivity, 8))
            addView(ThemeHelper.badge(this@MainActivity, "Experimental", ThemeHelper.TIER_EXPERIMENTAL))
        }
        root.addView(legendRow)
        root.addView(ThemeHelper.spacer(this, 12))

        // Core v1 Measurements
        root.addView(ThemeHelper.sectionLabel(this, "Core Measurements (v1)"))
        MeasurementCatalog.all.filter { !it.isExperimental }.forEach { desc ->
            root.addView(buildMeasurementCard(desc))
        }

        // Experimental Lab Preview
        root.addView(ThemeHelper.sectionLabel(this, "Experimental Lab (Multi-Sensor Tricks)"))
        MeasurementCatalog.all.filter { it.isExperimental }.forEach { desc ->
            root.addView(buildMeasurementCard(desc))
        }

        root.addView(ThemeHelper.spacer(this, 6))
        val roadmapCard = ThemeHelper.card(this).apply {
            addView(ThemeHelper.title(this@MainActivity, "Planned Phase 2 Lab Ideas", 14f))
            addView(ThemeHelper.spacer(this@MainActivity, 4))
            addView(
                ThemeHelper.body(
                    this@MainActivity,
                    "• Fulcrum/seesaw tilt balance scale (Estimate)\n" +
                        "• Mains 50/60 Hz flicker detector via Camera rolling shutter (Estimate)\n" +
                        "• AC relative load detector (single-wire caveat, Experimental)\n" +
                        "• Acoustic chirp echo distance & Doppler hand speed\n" +
                        "• Vibration / motor RPM FFT & calibration mini-games",
                    12f,
                    ThemeHelper.TEXT_MUTED
                )
            )
        }
        root.addView(roadmapCard)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun buildMeasurementCard(desc: MeasurementDescriptor): LinearLayout {
        val tierColor = when (desc.defaultTier) {
            EvidenceTier.RELIABLE -> ThemeHelper.TIER_RELIABLE
            EvidenceTier.ESTIMATE -> ThemeHelper.TIER_ESTIMATE
            EvidenceTier.EXPERIMENTAL -> ThemeHelper.TIER_EXPERIMENTAL
        }
        val availabilityNote = availabilityTag(desc.id)

        return ThemeHelper.card(this, if (desc.isExperimental) ThemeHelper.TIER_EXPERIMENTAL else ThemeHelper.BORDER).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                startActivity(
                    Intent(this@MainActivity, MeasurementActivity::class.java)
                        .putExtra(MeasurementActivity.EXTRA_MEASUREMENT_ID, desc.id)
                )
            }

            val topRow = ThemeHelper.row(this@MainActivity)
            topRow.addView(ThemeHelper.badge(this@MainActivity, desc.defaultTier.displayName, tierColor))
            if (availabilityNote.isNotEmpty()) {
                topRow.addView(ThemeHelper.spacerHorizontal(this@MainActivity, 8))
                topRow.addView(ThemeHelper.body(this@MainActivity, availabilityNote, 11f, ThemeHelper.TEXT_MUTED))
            }
            addView(topRow)

            addView(ThemeHelper.spacer(this@MainActivity, 8))
            addView(ThemeHelper.title(this@MainActivity, desc.title, 16.5f))
            addView(ThemeHelper.spacer(this@MainActivity, 3))
            addView(ThemeHelper.body(this@MainActivity, desc.shortDescription, 13f))
            addView(ThemeHelper.spacer(this@MainActivity, 6))
            addView(ThemeHelper.body(this@MainActivity, "Sensor: ${desc.sensorsUsed}", 11.5f, ThemeHelper.TEXT_MUTED))
        }
    }

    private fun availabilityTag(id: String): String = when (id) {
        MeasurementIds.TILT_ACCEL, MeasurementIds.SPRING_SCALE ->
            if (DeviceSensorInventory.hasSensor(this, Sensor.TYPE_ACCELEROMETER)) "Ready" else "No accelerometer"
        MeasurementIds.AUDIO_FREQ ->
            if (DeviceSensorInventory.hasMicrophone(this)) "Needs Mic perm" else "No mic"
        MeasurementIds.LIGHT ->
            if (DeviceSensorInventory.hasSensor(this, Sensor.TYPE_LIGHT)) "Hardware lux" else "Camera fallback"
        MeasurementIds.MAGNETIC ->
            if (DeviceSensorInventory.hasSensor(this, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED)) "Raw uncal available"
            else if (DeviceSensorInventory.hasSensor(this, Sensor.TYPE_MAGNETIC_FIELD)) "Calibrated mag"
            else "No magnetometer"
        MeasurementIds.SPEED ->
            if (DeviceSensorInventory.hasGps(this)) "GPS + Camera fallback" else "Camera fallback"
        else -> ""
    }

    private fun ThemeHelper.spacerHorizontal(context: Activity, widthDp: Int): android.view.View =
        android.view.View(context).apply {
            layoutParams = LinearLayout.LayoutParams(ThemeHelper.dp(context, widthDp), 1)
        }
}
