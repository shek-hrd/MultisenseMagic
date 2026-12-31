package com.multisensemagic.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight custom Canvas time-series plot (no external charting dependencies).
 */
class LivePlotView(context: Context) : View(context) {
    private val points = ArrayDeque<Double>()
    private val maxPoints = 120
    private var lineColor = ThemeHelper.ACCENT_CYAN
    private var unitLabel = ""

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0F14.toInt() }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF212832.toInt()
        strokeWidth = 2f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        strokeWidth = 4f
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeHelper.TEXT_MUTED
        textSize = 26f
    }
    private val path = Path()

    fun configure(color: Int, unit: String) {
        lineColor = color
        linePaint.color = color
        unitLabel = unit
        invalidate()
    }

    fun pushValue(value: Double) {
        if (!value.isFinite()) return
        if (points.size >= maxPoints) points.removeFirst()
        points.addLast(value)
        invalidate()
    }

    fun clear() {
        points.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRoundRect(0f, 0f, w, h, 18f, 18f, bgPaint)

        // Subtle horizontal grid
        for (i in 1..3) {
            val y = h * i / 4f
            canvas.drawLine(0f, y, w, y, gridPaint)
        }

        if (points.size < 2) {
            canvas.drawText("Waiting for samples...", 24f, h / 2f, textPaint)
            return
        }

        var minV = points.minOrNull() ?: 0.0
        var maxV = points.maxOrNull() ?: 1.0
        if (abs(maxV - minV) < 1e-6) {
            minV -= 1.0
            maxV += 1.0
        } else {
            val pad = (maxV - minV) * 0.12
            minV -= pad
            maxV += pad
        }

        val leftPad = 14f
        val rightPad = 14f
        val topPad = 24f
        val bottomPad = 20f
        val plotW = max(1f, w - leftPad - rightPad)
        val plotH = max(1f, h - topPad - bottomPad)

        path.reset()
        points.forEachIndexed { idx, value ->
            val x = leftPad + plotW * idx / (points.size - 1).toFloat()
            val norm = ((value - minV) / (maxV - minV)).toFloat()
            val y = topPad + plotH * (1f - norm)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, linePaint)
        canvas.drawText("${"%.1f".format(maxV)} $unitLabel", 18f, 26f, textPaint)
        canvas.drawText("${"%.1f".format(minV)} $unitLabel", 18f, h - 10f, textPaint)
    }
}

/**
 * 2D bubble level target for Tilt/Orientation feedback & steady-hand calibration.
 */
class BubbleLevelView(context: Context) : View(context) {
    private var pitchDeg = 0.0
    private var rollDeg = 0.0

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0F14.toInt() }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF30363D.toInt()
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF212832.toInt()
        strokeWidth = 2f
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeHelper.TIER_RELIABLE
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeHelper.TEXT_SECONDARY
        textSize = 26f
    }

    fun updateAngles(pitch: Double, roll: Double) {
        pitchDeg = pitch
        rollDeg = roll
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val radius = min(w, h) * 0.42f

        canvas.drawRoundRect(0f, 0f, w, h, 18f, 18f, bgPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawCircle(cx, cy, radius * 0.5f, ringPaint)
        canvas.drawCircle(cx, cy, radius * 0.16f, ringPaint)
        canvas.drawLine(cx - radius, cy, cx + radius, cy, crossPaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, crossPaint)

        // Clamp visual display at ±30°
        val normX = (rollDeg / 30.0).coerceIn(-1.0, 1.0).toFloat()
        val normY = (-pitchDeg / 30.0).coerceIn(-1.0, 1.0).toFloat()
        val dist = hypot(normX.toDouble(), normY.toDouble()).toFloat()
        val clampedX = if (dist > 1f) normX / dist else normX
        val clampedY = if (dist > 1f) normY / dist else normY

        val tiltMag = hypot(pitchDeg, rollDeg)
        bubblePaint.color = when {
            tiltMag < 1.0 -> ThemeHelper.CONF_HIGH
            tiltMag < 5.0 -> ThemeHelper.CONF_MEDIUM
            else -> ThemeHelper.ACCENT_CYAN
        }

        val bx = cx + clampedX * radius * 0.85f
        val by = cy + clampedY * radius * 0.85f
        canvas.drawCircle(bx, by, radius * 0.13f, bubblePaint)
        canvas.drawText("P ${"%+.1f".format(pitchDeg)}°   R ${"%+.1f".format(rollDeg)}°", 20f, h - 14f, textPaint)
    }
}

/**
 * Lightweight magnitude spectrum plot for Audio Frequency & vibration analysis.
 */
class SpectrumView(context: Context) : View(context) {
    private var bins = DoubleArray(0)
    private var maxHz = 4000.0
    private var peakHz = 0.0

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A0F14.toInt() }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ThemeHelper.ACCENT_CYAN }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeHelper.CONF_HIGH
        strokeWidth = 3f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeHelper.TEXT_MUTED
        textSize = 24f
    }

    fun updateSpectrum(magnitudes: DoubleArray, displayMaxHz: Double, peakFrequencyHz: Double) {
        bins = magnitudes
        maxHz = displayMaxHz
        peakHz = peakFrequencyHz
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRoundRect(0f, 0f, w, h, 18f, 18f, bgPaint)

        if (bins.isEmpty()) {
            canvas.drawText("Waiting for spectrum...", 24f, h / 2f, textPaint)
            return
        }

        val maxMag = (bins.maxOrNull() ?: 1.0).coerceAtLeast(1e-9)
        val padBottom = 34f
        val plotH = h - padBottom - 16f
        val barW = w / bins.size.toFloat()

        for (i in bins.indices) {
            val norm = (bins[i] / maxMag).toFloat().coerceIn(0f, 1f)
            val left = i * barW
            val top = 16f + plotH * (1f - norm)
            canvas.drawRect(left, top, left + max(1f, barW - 1f), h - padBottom, barPaint)
        }

        if (peakHz > 0.0 && maxHz > 0.0) {
            val px = ((peakHz / maxHz).coerceIn(0.0, 1.0) * w).toFloat()
            canvas.drawLine(px, 12f, px, h - padBottom, peakPaint)
        }

        canvas.drawText("0 Hz", 14f, h - 8f, textPaint)
        canvas.drawText("${"%.0f".format(maxHz / 2)} Hz", w * 0.44f, h - 8f, textPaint)
        canvas.drawText("${"%.0f".format(maxHz)} Hz", w - 98f, h - 8f, textPaint)
    }
}
