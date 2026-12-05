package com.omnikey.keyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.omnikey.keyboard.R

/** A preference that shows a colour swatch and opens a colour wheel. Stores "#RRGGBB". */
class ColorPreference @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : Preference(context, attrs) {
    init { widgetLayoutResource = R.layout.pref_color_swatch }

    private var value: String = "#7C5CFF"

    override fun onGetDefaultValue(a: android.content.res.TypedArray, index: Int): Any? = a.getString(index)

    override fun onSetInitialValue(defaultValue: Any?) {
        value = getPersistedString(defaultValue as? String ?: value)
        summary = value.uppercase()
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.findViewById(R.id.color_swatch)?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(parse(value))
            setStroke((context.resources.displayMetrics.density * 1.5f).toInt(), Color.GRAY)
        }
    }

    override fun onClick() {
        ColorPickerDialog.show(context, parse(value)) { color ->
            val hex = String.format("#%06X", 0xFFFFFF and color)
            if (callChangeListener(hex)) {
                value = hex
                persistString(hex)
                summary = hex
                notifyChanged()
            }
        }
    }

    private fun parse(s: String) = runCatching { Color.parseColor(s) }.getOrDefault(Color.MAGENTA)
}

object ColorPickerDialog {
    private val presets = listOf(
        "#000000", "#2A2F3A", "#FFFFFF", "#7C5CFF", "#2563EB", "#22D3EE", "#22C55E",
        "#FACC15", "#F97316", "#EF4444", "#EC4899", "#8B5E3C"
    )

    fun show(context: Context, initial: Int, onPicked: (Int) -> Unit) {
        val d = context.resources.displayMetrics.density
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * d).toInt(); setPadding(p, p, p, 0)
        }
        val preview = View(context)
        val hexField = EditText(context).apply { setSingleLine(); hint = "#RRGGBB" }
        val picker = HsvPicker(context)
        var updating = false

        fun showColor(c: Int, fromText: Boolean = false) {
            preview.background = GradientDrawable().apply { cornerRadius = 12 * d; setColor(c) }
            if (!fromText) {
                updating = true
                hexField.setText(String.format("#%06X", 0xFFFFFF and c))
                updating = false
            }
        }
        picker.onChanged = { showColor(it) }
        picker.setColor(initial)
        hexField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (updating) return
                val c = runCatching { Color.parseColor(s.toString().trim()) }.getOrNull() ?: return
                picker.setColor(c, notify = false)
                showColor(c, fromText = true)
            }
        })

        root.addView(picker, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (240 * d).toInt()))
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (12 * d).toInt(), 0, 0)
            addView(preview, LinearLayout.LayoutParams((56 * d).toInt(), (40 * d).toInt()).apply { marginEnd = (12 * d).toInt() })
            addView(hexField, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(row)
        val swatches = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, (12 * d).toInt(), 0, 0) }
        presets.forEach { hex ->
            val c = Color.parseColor(hex)
            swatches.addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); setStroke((1 * d).toInt(), Color.GRAY) }
                setOnClickListener { picker.setColor(c); showColor(c) }
            }, LinearLayout.LayoutParams(0, (24 * d).toInt(), 1f).apply { marginEnd = (4 * d).toInt() })
        }
        root.addView(swatches)
        showColor(initial)

        MaterialAlertDialogBuilder(context)
            .setTitle("Pick a colour")
            .setView(root)
            .setPositiveButton("Use colour") { _, _ -> onPicked(picker.color) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

/** Saturation/brightness square with a hue bar underneath. */
class HsvPicker(context: Context) : View(context) {
    private val hsv = floatArrayOf(260f, 0.6f, 1f)
    var onChanged: ((Int) -> Unit)? = null
    val color: Int get() = Color.HSVToColor(hsv)

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * resources.displayMetrics.density; color = Color.WHITE }
    private val square = RectF()
    private val hueBar = RectF()
    private var dragging = 0 // 1 square, 2 hue

    fun setColor(c: Int, notify: Boolean = true) {
        Color.colorToHSV(c, hsv)
        invalidate()
        if (notify) onChanged?.invoke(color)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val barH = 26 * d
        square.set(0f, 0f, w.toFloat(), h - barH - 14 * d)
        hueBar.set(0f, h - barH, w.toFloat(), h.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        val hueColor = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        val sat = LinearGradient(square.left, 0f, square.right, 0f, Color.WHITE, hueColor, Shader.TileMode.CLAMP)
        val value = LinearGradient(0f, square.top, 0f, square.bottom, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP)
        paint.shader = ComposeShader(value, sat, PorterDuff.Mode.MULTIPLY)
        canvas.drawRoundRect(square, 12 * d, 12 * d, paint)

        val hues = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) }
        paint.shader = LinearGradient(hueBar.left, 0f, hueBar.right, 0f, hues, null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(hueBar, 13 * d, 13 * d, paint)
        paint.shader = null

        val sx = square.left + hsv[1] * square.width()
        val sy = square.top + (1 - hsv[2]) * square.height()
        ring.color = if (hsv[2] > 0.5f) Color.BLACK else Color.WHITE
        canvas.drawCircle(sx, sy, 10 * d, ring)
        val hx = hueBar.left + hsv[0] / 360f * hueBar.width()
        ring.color = Color.WHITE
        canvas.drawCircle(hx, hueBar.centerY(), 11 * d, ring)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) {
            dragging = if (e.y >= hueBar.top - 8 * d) 2 else 1
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        when (dragging) {
            1 -> {
                hsv[1] = ((e.x - square.left) / square.width()).coerceIn(0f, 1f)
                hsv[2] = (1 - (e.y - square.top) / square.height()).coerceIn(0f, 1f)
            }
            2 -> hsv[0] = ((e.x - hueBar.left) / hueBar.width() * 360f).coerceIn(0f, 359.9f)
        }
        if (e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL) dragging = 0
        invalidate()
        onChanged?.invoke(color)
        return true
    }
}
