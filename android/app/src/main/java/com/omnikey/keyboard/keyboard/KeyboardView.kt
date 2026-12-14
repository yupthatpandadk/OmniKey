package com.omnikey.keyboard.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import com.omnikey.keyboard.theme.KeyboardTheme
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class ShiftState { OFF, ON, LOCKED }

/**
 * Draws a [KeyboardLayout] on a canvas and turns touches into key presses,
 * long-press accent popups, swipe-typing paths, space-bar cursor control
 * and delete repeat.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onKey(key: Key)
        fun onText(text: String)
        fun onSwipe(path: String)
        /** Full gesture: finger points, letter→key centre, key width. Default falls back to [onSwipe]. */
        fun onGesture(path: String, points: List<PointF>, centers: Map<Char, PointF>, keyWidth: Float) = onSwipe(path)
        /** Slide left from ⌫ deletes words; [words] is how many so far. */
        fun onDeleteWords(words: Int) {}
        /** One-handed side buttons: "left", "right" or "off". */
        fun onOneHanded(mode: String) {}
        fun onCursor(steps: Int)
        fun onSpaceLongPress()
        fun onPress()
        fun enterLabel(): String
        fun spaceLabel(): String
    }

    private class KeyBox(val key: Key, val rect: RectF, val row: Int, val grouped: Boolean = false) {
        val isSpacer get() = key.type == KeyType.CHAR && key.label.isEmpty()
    }

    var layout: KeyboardLayout? = null
        set(value) { field = value; requestLayout(); computeBoxes(); invalidate() }
    var theme: KeyboardTheme? = null
        set(value) { field = value; invalidate() }
    var shift: ShiftState = ShiftState.OFF
        set(value) { field = value; invalidate() }
    var swipeEnabled = true
    var showHints = true
    var keyBorders = true
    var keyHeightPx = dp(50f)
        set(value) { field = value; requestLayout() }
    /** "off", "left" or "right" — shrinks the keys toward one side. */
    var oneHanded = "off"
        set(value) { field = value; computeBoxes(); invalidate() }
    /** How far bubbles may draw above this view (the strip above it). Parents must not clip. */
    var overflowTopPx = 0f
    var keyGapDp = 3f
    var keyRadiusDp = 7f
    var labelScale = 1f
    var showPreview = true
    var showTrail = true
    var longPressMs = 330L
    var cursorStepDp = 11f
    var keyTypeface: Typeface = Typeface.DEFAULT
        set(value) { field = value; textPaint.typeface = value; invalidate() }

    private val boxes = mutableListOf<KeyBox>()
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val bgRect = Rect()
    private val bgPaint = Paint()

    // ---- touch state ----
    private val uiHandler = Handler(Looper.getMainLooper())
    private var activePointerId = -1
    private var pressed: KeyBox? = null
    private var downX = 0f
    private var downY = 0f
    private var mode = Mode.NONE
    private var popupOptions: List<String> = emptyList()
    private var popupRect = RectF()
    private var popupIndex = 0
    private var lastCursorX = 0f
    private val swipePoints = mutableListOf<PointF>()
    private val swipeKeys = StringBuilder()

    private enum class Mode { NONE, TAP, POPUP, SWIPE, CURSOR, REPEAT_DELETE, DELETE_SWIPE }
    private var deletedWords = 0

    private val longPressRunnable = Runnable { onLongPress() }
    private var repeatCount = 0
    /** Hold ⌫: letters first, then whole words after a second (like Gboard). */
    private val repeatRunnable = object : Runnable {
        override fun run() {
            repeatCount++
            if (repeatCount > 22) {
                listener.onDeleteWords(1)
                uiHandler.postDelayed(this, 160)
            } else {
                listener.onKey(Key("⌫", KeyType.DELETE))
                uiHandler.postDelayed(this, 45)
            }
        }
    }

    // ------------------------------------------------------------------ layout

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val rows = layout?.rows?.size ?: 4
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, rows * keyHeightPx + dp(8f))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = computeBoxes()

    private fun computeBoxes() {
        boxes.clear()
        val l = layout ?: return
        if (width == 0) return
        val padTop = dp(4f).toFloat()
        val fullW = width.toFloat()
        val areaW = if (oneHanded == "off") fullW else fullW * 0.82f
        val areaX = when (oneHanded) { "right" -> fullW - areaW; else -> 0f }
        // Like Gboard, every row fills the full width (the shift and bottom rows get wider keys)
        l.rows.forEachIndexed { r, row ->
            val rowUnits = row.sumOf { it.width.toDouble() }.toFloat()
            val unitW = areaW / rowUnits
            var x = areaX
            val top = padTop + r * keyHeightPx
            row.forEach { key ->
                val w = key.width * unitW
                boxes += KeyBox(key, RectF(x, top, x + w, top + keyHeightPx), r)
                x += w
            }
        }
        // Gboard number pad: one tall key on the left holding + − * /
        if (l.id == "numpad" && l.rows.size >= 4) {
            val firsts = (0..2).map { r -> boxes.first { it.row == r } }
            boxes.removeAll(firsts.toSet())
            val union = RectF(firsts[0].rect.left, firsts[0].rect.top, firsts[0].rect.right, firsts[2].rect.bottom)
            groupRect = union
            val ops = listOf("+", "-", "*", "/")
            val h = union.height() / ops.size
            ops.forEachIndexed { i, op ->
                boxes += KeyBox(Key(op), RectF(union.left, union.top + i * h, union.right, union.top + (i + 1) * h), i.coerceAtMost(2), grouped = true)
            }
        } else groupRect = null
    }

    private var groupRect: RectF? = null

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        val t = theme ?: return
        val img = t.backgroundImage
        if (img != null) {
            // centre-crop the picture
            val scale = max(width / img.width.toFloat(), height / img.height.toFloat())
            val sw = (width / scale).toInt(); val sh = (height / scale).toInt()
            val sx = (img.width - sw) / 2; val sy = (img.height - sh) / 2
            bgRect.set(sx, sy, sx + sw, sy + sh)
            canvas.drawBitmap(img, bgRect, Rect(0, 0, width, height), null)
        } else {
            // Only our own area: drawColor would also paint over the suggestion strip,
            // because parents don't clip us (so key pop-ups can rise above the top row).
            bgPaint.color = t.background
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        }

        val gap = keyGapDp * density
        val radius = keyRadiusDp * density
        textPaint.color = t.text
        hintPaint.color = t.hint
        hintPaint.textSize = 10f * density
        shadowPaint.color = t.keyBorder

        val gStyle = t.gboardStyle
        val hGap = if (gStyle) gap * 0.8f else gap
        val vGap = if (gStyle) gap * 1.8f else gap
        val lastRow = (layout?.rows?.size ?: 0) - 1
        groupRect?.let { g ->
            keyPaint.color = t.specialKey
            canvas.drawRoundRect(RectF(g.left + hGap, g.top + vGap, g.right - hGap, g.bottom - vGap), radius, radius, keyPaint)
        }
        for (b in boxes) {
            if (b.isSpacer) continue
            val k = b.key
            if (b.grouped) {
                val isPressed = pressed === b && mode != Mode.SWIPE
                if (isPressed) {
                    keyPaint.color = t.keyPressed
                    canvas.drawRoundRect(RectF(b.rect.left + hGap, b.rect.top + vGap / 2, b.rect.right - hGap, b.rect.bottom - vGap / 2), radius, radius, keyPaint)
                }
                textPaint.color = t.text
                textPaint.textSize = labelScale * density * 22f
                canvas.drawText(k.label, b.rect.centerX(), b.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
                continue
            }
            val r = RectF(b.rect.left + hGap, b.rect.top + vGap, b.rect.right - hGap, b.rect.bottom - vGap)
            val isPressed = pressed === b && mode != Mode.SWIPE
            val numpad = layout?.id == "numpad"
            val bottomPunct = gStyle && k.type == KeyType.CHAR && (
                (b.row == lastRow && !(numpad && k.label.firstOrNull()?.isDigit() == true)) ||
                    (numpad && k.label.firstOrNull()?.isDigit() != true))
            val special = k.type != KeyType.CHAR && k.type != KeyType.SPACE || bottomPunct
            keyPaint.color = when {
                k.type == KeyType.ENTER && !gStyle -> if (isPressed) ColorUtils.blendARGB(t.accent, t.text, 0.25f) else t.accent
                isPressed -> t.keyPressed
                k.type == KeyType.SHIFT && shift != ShiftState.OFF ->
                    if (gStyle) ColorUtils.blendARGB(t.specialKey, t.text, 0.15f) else ColorUtils.blendARGB(t.specialKey, t.accent, 0.45f)
                special -> t.specialKey
                else -> t.key
            }
            val pill = gStyle && (k.type == KeyType.ENTER || k.type == KeyType.LETTERS ||
                (k.type == KeyType.SYMBOLS && layout?.isLetters == true))
            val rad = if (pill) r.height() / 2f else radius
            if (keyBorders && !gStyle) canvas.drawRoundRect(RectF(r.left, r.top + 1.5f * density, r.right, r.bottom + 1.5f * density), rad, rad, shadowPaint)
            canvas.drawRoundRect(r, rad, rad, keyPaint)

            // Line icons for the special keys in the Gboard look
            val icon = if (gStyle) iconFor(k) else null
            if (icon != null) {
                iconPaint.color = when {
                    k.type == KeyType.SHIFT && shift == ShiftState.LOCKED -> t.accent
                    else -> t.text
                }
                val size = minOf(r.height() * 0.55f, 24f * density) * (if (k.type == KeyType.EMOJI || k.type == KeyType.LANGUAGE) 1.05f else 1f)
                com.omnikey.keyboard.ui.Icons.draw(canvas, icon, r.centerX(), r.centerY(), size, iconPaint)
            } else if (k.type == KeyType.NUMPAD) {
                // Gboard draws "12 / 34" on two lines
                textPaint.color = t.text
                textPaint.textSize = labelScale * density * 13f
                val lh = textPaint.textSize * 1.05f
                textPaint.isFakeBoldText = true
                canvas.drawText("12", r.centerX(), r.centerY() - 2f * density, textPaint)
                canvas.drawText("34", r.centerX(), r.centerY() - 2f * density + lh, textPaint)
                textPaint.isFakeBoldText = false
            } else {
                val label = displayLabel(k)
                textPaint.color = if (k.type == KeyType.ENTER && !gStyle) t.onAccent else t.text
                textPaint.textSize = labelScale * density * when {
                    k.type == KeyType.SPACE -> 14f
                    numpad && k.type == KeyType.CHAR && label.firstOrNull()?.isDigit() == true -> 27f
                    label.length > 2 -> 15f
                    k.type != KeyType.CHAR -> 20f
                    gStyle -> 23f
                    else -> 22f
                }
                if (k.type == KeyType.SPACE) textPaint.color = t.hint
                if (k.type == KeyType.SHIFT && shift == ShiftState.LOCKED) textPaint.color = t.accent
                val cy = r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2
                canvas.drawText(label, r.centerX(), cy, textPaint)
            }

            if (showHints && k.hint != null) {
                canvas.drawText(k.hint, r.right - 5f * density, r.top + 12f * density, hintPaint)
            }
        }

        // One-handed: Gboard-style buttons in the empty side
        sideArea()?.let { side ->
            iconPaint.color = t.text
            val I = com.omnikey.keyboard.ui.Icons
            val sz = 26f * density
            I.draw(canvas, if (oneHanded == "left") I.RIGHT else I.LEFT, side.centerX(), side.top + side.height() * 0.3f, sz, iconPaint)
            I.draw(canvas, I.EXPAND, side.centerX(), side.top + side.height() * 0.7f, sz * 0.85f, iconPaint)
        }

        // Key preview bubble for character keys
        val p = pressed
        if (showPreview && p != null && mode == Mode.TAP && p.key.type == KeyType.CHAR && p.key.label.isNotEmpty()) {
            drawPreview(canvas, p, t)
        }
        if (mode == Mode.POPUP) drawPopup(canvas, t)
        if (showTrail && mode == Mode.SWIPE && swipePoints.size > 1) {
            trailPaint.color = ColorUtils.setAlphaComponent(t.accent, 200)
            trailPaint.strokeWidth = 6f * density
            // Gboard-style trail: only the last part, thinner and fainter towards the tail
            val from = maxOf(1, swipePoints.size - 40)
            val count = swipePoints.size - from
            for (i in from until swipePoints.size) {
                val f = (i - from + 1).toFloat() / count
                trailPaint.alpha = (60 + 180 * f).toInt()
                trailPaint.strokeWidth = (2f + 5f * f) * density
                canvas.drawLine(swipePoints[i - 1].x, swipePoints[i - 1].y, swipePoints[i].x, swipePoints[i].y, trailPaint)
            }
        }
    }

    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun iconFor(k: Key): String? {
        val I = com.omnikey.keyboard.ui.Icons
        return when (k.type) {
            KeyType.SHIFT -> when (shift) { ShiftState.OFF -> I.SHIFT; ShiftState.ON -> I.SHIFT_ON; ShiftState.LOCKED -> I.CAPS_LOCK }
            KeyType.DELETE -> I.BACKSPACE
            KeyType.EMOJI -> I.EMOJI
            KeyType.LANGUAGE -> I.GLOBE
            KeyType.ENTER -> when (listener.enterLabel()) {
                "🔍" -> I.SEARCH
                "➤" -> I.SEND
                "➜", "⇥" -> I.ARROW
                "✓" -> I.CHECK
                else -> I.ENTER
            }
            else -> null
        }
    }

    private fun displayLabel(k: Key): String = when (k.type) {
        KeyType.CHAR -> if (shift != ShiftState.OFF && layout?.isLetters == true) k.label.uppercase() else k.label
        KeyType.SPACE -> if (layout?.id == "numpad") "␣" else listener.spaceLabel()
        KeyType.ENTER -> listener.enterLabel()
        KeyType.SHIFT -> if (shift == ShiftState.LOCKED) "⇪" else "⇧"
        else -> k.label
    }

    private fun drawPreview(canvas: Canvas, b: KeyBox, t: KeyboardTheme) {
        val w = b.rect.width() * 1.1f
        val h = b.rect.height() * 1.15f
        // Always above the finger, like Gboard: the top row's bubble may draw up over the strip.
        var top = b.rect.top - h + dp(2f)
        if (top < -overflowTopPx) top = -overflowTopPx
        val left = b.rect.centerX() - w / 2
        val r = RectF(left, top, left + w, top + h)
        keyPaint.color = t.keyPressed
        canvas.drawRoundRect(r, 10f * density, 10f * density, keyPaint)
        textPaint.color = t.text
        textPaint.textSize = 28f * density
        val label = displayLabel(b.key)
        canvas.drawText(label, r.centerX(), r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
    }

    private fun drawPopup(canvas: Canvas, t: KeyboardTheme) {
        keyPaint.color = t.specialKey
        canvas.drawRoundRect(popupRect, 10f * density, 10f * density, shadowPaint)
        canvas.drawRoundRect(popupRect, 10f * density, 10f * density, keyPaint)
        val cellW = popupRect.width() / popupOptions.size
        textPaint.textSize = 22f * density
        popupOptions.forEachIndexed { i, s ->
            val cell = RectF(popupRect.left + i * cellW, popupRect.top, popupRect.left + (i + 1) * cellW, popupRect.bottom)
            if (i == popupIndex) {
                keyPaint.color = t.accent
                canvas.drawRoundRect(RectF(cell.left + 3, cell.top + 3, cell.right - 3, cell.bottom - 3), 8f * density, 8f * density, keyPaint)
                textPaint.color = t.onAccent
            } else textPaint.color = t.text
            val label = if (shift != ShiftState.OFF) s.uppercase() else s
            canvas.drawText(label, cell.centerX(), cell.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        }
    }

    // ------------------------------------------------------------------ touch

    private fun findBox(x: Float, y: Float): KeyBox? {
        val hit = boxes.firstOrNull { it.rect.contains(x, y) }
        if (hit != null && !hit.isSpacer) return hit
        // Outside any key or on a spacer: pick the nearest real key.
        return boxes.filter { !it.isSpacer }.minByOrNull {
            val dx = max(0f, max(it.rect.left - x, x - it.rect.right))
            val dy = max(0f, max(it.rect.top - y, y - it.rect.bottom))
            dx * dx + dy * dy
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = e.getPointerId(0)
                startPress(e.x, e.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Fast two-thumb typing: finish the current key, then track the new finger.
                finishPress(commit = true)
                val idx = e.actionIndex
                activePointerId = e.getPointerId(idx)
                startPress(e.getX(idx), e.getY(idx))
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = e.findPointerIndex(activePointerId)
                if (idx >= 0) movePress(e.getX(idx), e.getY(idx))
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.getPointerId(e.actionIndex) == activePointerId) {
                    finishPress(commit = true)
                    activePointerId = -1
                }
            }
            MotionEvent.ACTION_UP -> finishPress(commit = true)
            MotionEvent.ACTION_CANCEL -> finishPress(commit = false)
        }
        return true
    }

    /** The empty side in one-handed mode: [switch side] on top, [full size] below (like Gboard). */
    private fun sideArea(): RectF? {
        if (oneHanded == "off" || width == 0) return null
        val w = width * 0.18f
        return if (oneHanded == "left") RectF(width - w, 0f, width.toFloat(), height.toFloat()) else RectF(0f, 0f, w, height.toFloat())
    }

    private fun startPress(x: Float, y: Float) {
        sideArea()?.let { side ->
            if (side.contains(x, y)) {
                listener.onPress()
                listener.onOneHanded(if (y < side.centerY()) (if (oneHanded == "left") "right" else "left") else "off")
                return
            }
        }
        val b = findBox(x, y) ?: return
        pressed = b
        downX = x; downY = y; lastCursorX = x
        mode = Mode.TAP
        swipePoints.clear(); swipeKeys.clear()
        swipePoints += PointF(x, y)
        if (b.key.type == KeyType.CHAR) swipeKeys.append(b.key.label)
        listener.onPress()
        val delay = if (b.key.type == KeyType.DELETE) 400L else longPressMs
        uiHandler.postDelayed(longPressRunnable, delay)
        invalidate()
    }

    private fun movePress(x: Float, y: Float) {
        val b = pressed ?: return
        val dist = hypot(x - downX, y - downY)
        when (mode) {
            Mode.TAP -> {
                if (b.key.type == KeyType.DELETE && downX - x > dp(20f)) {
                    // Gboard: slide left from ⌫ to delete whole words
                    uiHandler.removeCallbacks(longPressRunnable)
                    mode = Mode.DELETE_SWIPE
                    deletedWords = 0
                } else if (b.key.type == KeyType.SPACE && abs(x - downX) > dp(14f)) {
                    uiHandler.removeCallbacks(longPressRunnable)
                    mode = Mode.CURSOR
                    lastCursorX = x
                } else if (swipeEnabled && layout?.isLetters == true && b.key.type == KeyType.CHAR &&
                    dist > b.rect.width() * 0.75f
                ) {
                    uiHandler.removeCallbacks(longPressRunnable)
                    mode = Mode.SWIPE
                } else if (b.key.type == KeyType.CHAR && dist > b.rect.width() * 0.6f) {
                    // Finger slid to another key before lifting: retarget (no swipe).
                    val nb = findBox(x, y)
                    if (nb != null && nb !== b && nb.key.type == KeyType.CHAR && !swipeEnabled) {
                        uiHandler.removeCallbacks(longPressRunnable)
                        pressed = nb
                    }
                }
            }
            Mode.DELETE_SWIPE -> {
                val words = ((downX - x - dp(20f)) / dp(28f)).toInt() + 1
                if (words > deletedWords) {
                    repeat(words - deletedWords) { listener.onDeleteWords(1) }
                    deletedWords = words
                }
            }
            Mode.CURSOR -> {
                val step = dp(cursorStepDp)
                val delta = ((x - lastCursorX) / step).toInt()
                if (delta != 0) {
                    listener.onCursor(delta)
                    lastCursorX += delta * step
                }
            }
            Mode.POPUP -> {
                val cellW = popupRect.width() / popupOptions.size
                popupIndex = ((x - popupRect.left) / cellW).toInt().coerceIn(0, popupOptions.size - 1)
            }
            Mode.SWIPE -> {
                swipePoints += PointF(x, y)
                val nb = boxes.firstOrNull { it.rect.contains(x, y) }
                if (nb != null && nb.key.type == KeyType.CHAR && nb.key.label.isNotEmpty()) {
                    val ch = nb.key.label
                    if (swipeKeys.isEmpty() || swipeKeys.last().toString() != ch) swipeKeys.append(ch)
                }
            }
            else -> {}
        }
        invalidate()
    }

    private fun onLongPress() {
        val b = pressed ?: return
        when {
            b.key.type == KeyType.DELETE -> {
                mode = Mode.REPEAT_DELETE
                repeatCount = 0
                uiHandler.post(repeatRunnable)
            }
            b.key.type == KeyType.SPACE -> {
                mode = Mode.NONE
                pressed = null
                listener.onSpaceLongPress()
            }
            b.key.popup.isNotEmpty() -> {
                popupOptions = b.key.popup
                val cellW = max(b.rect.width(), dp(36f).toFloat())
                val w = cellW * popupOptions.size
                var left = b.rect.centerX() - cellW / 2
                left = min(left, width - w - dp(2f)).coerceAtLeast(dp(2f).toFloat())
                val h = b.rect.height()
                val top = (b.rect.top - h).coerceAtLeast(-overflowTopPx)
                popupRect = RectF(left, top, left + w, top + h)
                popupIndex = 0
                mode = Mode.POPUP
                listener.onPress()
            }
        }
        invalidate()
    }

    private fun finishPress(commit: Boolean) {
        uiHandler.removeCallbacks(longPressRunnable)
        uiHandler.removeCallbacks(repeatRunnable)
        val b = pressed
        if (commit && b != null) {
            when (mode) {
                Mode.TAP -> listener.onKey(b.key)
                Mode.POPUP -> popupOptions.getOrNull(popupIndex)?.let { listener.onText(it) }
                Mode.SWIPE -> if (swipeKeys.length >= 2) {
                    val centers = HashMap<Char, PointF>()
                    var kw = 0f
                    boxes.forEach { kb ->
                        val l = kb.key.label
                        if (kb.key.type == KeyType.CHAR && l.length == 1 && l[0].isLetter()) {
                            centers[l[0]] = PointF(kb.rect.centerX(), kb.rect.centerY()); kw = kb.rect.width()
                        }
                    }
                    listener.onGesture(swipeKeys.toString(), swipePoints.toList(), centers, kw)
                } else listener.onKey(b.key)
                Mode.DELETE_SWIPE -> {}
                else -> {}
            }
        }
        pressed = null
        mode = Mode.NONE
        swipePoints.clear()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        uiHandler.removeCallbacksAndMessages(null)
    }
}
