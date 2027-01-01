package com.multisensemagic.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pure Android View styling helpers (zero AndroidX/Compose dependencies) for a crisp
 * dark scientific-lab look across API 21 through API 35.
 */
object ThemeHelper {
    const val BG_DARK = 0xFF0D1117.toInt()
    const val BG_CARD = 0xFF161B22.toInt()
    const val BG_ELEVATED = 0xFF1F2630.toInt()
    const val BORDER = 0xFF30363D.toInt()

    const val TEXT_PRIMARY = 0xFFF0F6FC.toInt()
    const val TEXT_SECONDARY = 0xFF9BA7B4.toInt()
    const val TEXT_MUTED = 0xFF6E7681.toInt()

    const val ACCENT_CYAN = 0xFF38BDF8.toInt()
    const val ACCENT_BLUE = 0xFF58A6FF.toInt()

    const val TIER_RELIABLE = 0xFF2EA043.toInt()
    const val TIER_ESTIMATE = 0xFFD29922.toInt()
    const val TIER_EXPERIMENTAL = 0xFFBC68FF.toInt()

    const val CONF_HIGH = 0xFF3FB950.toInt()
    const val CONF_MEDIUM = 0xFFE3B341.toInt()
    const val CONF_LOW = 0xFFF85149.toInt()

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun roundedBg(fillColor: Int, radiusDp: Int, context: Context, strokeColor: Int = BORDER, strokeWidthDp: Int = 1): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fillColor)
            cornerRadius = dp(context, radiusDp).toFloat()
            if (strokeWidthDp > 0) {
                setStroke(dp(context, strokeWidthDp), strokeColor)
            }
        }
    }

    fun card(context: Context, strokeColor: Int = BORDER): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(BG_CARD, 14, context, strokeColor, 1)
            val pad = dp(context, 14)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(context, 12)
            }
        }
    }

    fun badge(context: Context, label: String, color: Int): TextView {
        return TextView(context).apply {
            text = label.uppercase()
            setTextColor(color)
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            val tinted = Color.argb(38, Color.red(color), Color.green(color), Color.blue(color))
            background = roundedBg(tinted, 6, context, color, 1)
            setPadding(dp(context, 8), dp(context, 3), dp(context, 8), dp(context, 3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    fun title(context: Context, textStr: String, sizeSp: Float = 18f): TextView {
        return TextView(context).apply {
            text = textStr
            setTextColor(TEXT_PRIMARY)
            textSize = sizeSp
            typeface = Typeface.DEFAULT_BOLD
        }
    }

    fun body(context: Context, textStr: String, sizeSp: Float = 13f, color: Int = TEXT_SECONDARY): TextView {
        return TextView(context).apply {
            text = textStr
            setTextColor(color)
            textSize = sizeSp
            setLineSpacing(dp(context, 2).toFloat(), 1.0f)
        }
    }

    fun sectionLabel(context: Context, textStr: String): TextView {
        return TextView(context).apply {
            text = textStr.uppercase()
            setTextColor(TEXT_MUTED)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(context, 8)
                bottomMargin = dp(context, 6)
            }
        }
    }

    fun primaryButton(context: Context, label: String, accentColor: Int = ACCENT_CYAN, onClick: () -> Unit): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            setTextColor(0xFF071018.toInt())
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            background = roundedBg(accentColor, 10, context, accentColor, 0)
            setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10))
            setOnClickListener { onClick() }
        }
    }

    fun secondaryButton(context: Context, label: String, onClick: () -> Unit): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            setTextColor(TEXT_PRIMARY)
            textSize = 13.5f
            background = roundedBg(BG_ELEVATED, 10, context, BORDER, 1)
            setPadding(dp(context, 12), dp(context, 9), dp(context, 12), dp(context, 9))
            setOnClickListener { onClick() }
        }
    }

    fun row(context: Context): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    fun spacer(context: Context, heightDp: Int): View {
        return View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(context, heightDp)
            )
        }
    }
}
