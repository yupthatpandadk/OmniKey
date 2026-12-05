package com.omnikey.keyboard.panels

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.omnikey.keyboard.theme.KeyboardTheme

/** Tiny helpers so every panel looks the same without XML layouts. */
object Ui {
    fun dp(c: Context, v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.resources.displayMetrics).toInt()

    fun rounded(color: Int, radiusPx: Float, stroke: Int? = null, strokeW: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radiusPx
        if (stroke != null) setStroke(strokeW, stroke)
    }

    fun ripple(base: android.graphics.drawable.Drawable, t: KeyboardTheme) =
        RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(t.text, 50)), base, null)

    /** A pill shaped button. */
    fun chip(c: Context, t: KeyboardTheme, text: String, selected: Boolean = false, onClick: (View) -> Unit): TextView =
        TextView(c).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(if (selected) t.onAccent else t.text)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            val padH = dp(c, 12f); val padV = dp(c, 6f)
            setPadding(padH, padV, padH, padV)
            background = ripple(rounded(if (selected) t.accent else t.key, dp(c, 18f).toFloat()), t)
            isClickable = true
            setOnClickListener(onClick)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(c, 6f)
            }
        }

    /** A square-ish icon button for bottom bars. */
    fun iconButton(c: Context, t: KeyboardTheme, text: String, weight: Float = 1f, onClick: (View) -> Unit): TextView =
        TextView(c).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (text.length > 2) 14f else 18f)
            setTextColor(t.text)
            gravity = Gravity.CENTER
            background = ripple(rounded(t.specialKey, dp(c, 8f).toFloat()), t)
            isClickable = true
            setOnClickListener(onClick)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
                val m = dp(c, 3f); setMargins(m, m, m, m)
            }
        }

    fun label(c: Context, t: KeyboardTheme, text: String, sizeSp: Float = 14f, color: Int = t.text) = TextView(c).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
    }

    fun hScroll(c: Context, child: LinearLayout) = HorizontalScrollView(c).apply {
        isHorizontalScrollBarEnabled = false
        addView(child)
    }

    fun row(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    fun column(c: Context) = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
}
