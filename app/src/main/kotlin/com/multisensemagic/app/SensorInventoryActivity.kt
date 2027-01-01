package com.multisensemagic.app

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import com.multisensemagic.app.sensors.DeviceSensorInventory
import com.multisensemagic.app.ui.ThemeHelper

/**
 * Shows the exact physical sensors reported by this device (vendor, name, max Hz, range),
 * helping diagnose Samsung Galaxy hardware differences and Nyquist limits.
 */
class SensorInventoryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(ThemeHelper.BG_DARK)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = ThemeHelper.dp(this@SensorInventoryActivity, 16)
            setPadding(pad, pad + ThemeHelper.dp(this@SensorInventoryActivity, 6), pad, pad * 2)
        }

        val headerRow = ThemeHelper.row(this).apply {
            addView(ThemeHelper.secondaryButton(this@SensorInventoryActivity, "← Back") { finish() })
        }
        root.addView(headerRow)
        root.addView(ThemeHelper.spacer(this, 10))
        root.addView(ThemeHelper.title(this, "Device Sensor Inventory", 22f))
        root.addView(ThemeHelper.spacer(this, 4))
        root.addView(ThemeHelper.body(this, DeviceSensorInventory.deviceSummary(), 13f))
        root.addView(ThemeHelper.spacer(this, 12))

        root.addView(ThemeHelper.sectionLabel(this, "Subsystems"))
        root.addView(
            ThemeHelper.card(this).apply {
                addView(
                    ThemeHelper.body(
                        this@SensorInventoryActivity,
                        "Microphone: ${yesNo(DeviceSensorInventory.hasMicrophone(this@SensorInventoryActivity))}\n" +
                            "Camera: ${yesNo(DeviceSensorInventory.hasCamera(this@SensorInventoryActivity))}\n" +
                            "GPS Hardware: ${yesNo(DeviceSensorInventory.hasGps(this@SensorInventoryActivity))}",
                        13f,
                        ThemeHelper.TEXT_PRIMARY
                    )
                )
            }
        )

        root.addView(ThemeHelper.sectionLabel(this, "Motion & Environment Sensors"))
        val sensors = DeviceSensorInventory.listSensors(this)
        if (sensors.isEmpty()) {
            root.addView(ThemeHelper.body(this, "No standard hardware sensors reported."))
        } else {
            sensors.forEach { s ->
                root.addView(
                    ThemeHelper.card(this).apply {
                        val top = ThemeHelper.row(this@SensorInventoryActivity)
                        top.addView(ThemeHelper.title(this@SensorInventoryActivity, s.typeLabel, 15f))
                        if (s.isUncalibrated) {
                            top.addView(
                                android.view.View(this@SensorInventoryActivity).apply {
                                    layoutParams = LinearLayout.LayoutParams(ThemeHelper.dp(this@SensorInventoryActivity, 8), 1)
                                }
                            )
                            top.addView(ThemeHelper.badge(this@SensorInventoryActivity, "RAW", ThemeHelper.ACCENT_CYAN))
                        }
                        addView(top)
                        addView(ThemeHelper.spacer(this@SensorInventoryActivity, 4))
                        val hzStr = if (s.maxRateHz > 0.0) "~${"%.0f".format(s.maxRateHz)} Hz (Nyquist ~${"%.0f".format(s.maxRateHz / 2.0)} Hz)" else "event-driven"
                        addView(
                            ThemeHelper.body(
                                this@SensorInventoryActivity,
                                "${s.name}\nVendor: ${s.vendor}\nMax rate: $hzStr\nRange: ±${"%.2f".format(s.maxRange)} • Resolution: ${s.resolution}",
                                12f
                            )
                        )
                    }
                )
            }
        }

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun yesNo(flag: Boolean): String = if (flag) "Available" else "Not detected"
}
