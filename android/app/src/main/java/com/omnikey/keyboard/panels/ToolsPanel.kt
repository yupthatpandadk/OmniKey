package com.omnikey.keyboard.panels

import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.omnikey.keyboard.OmniKeyService
import com.omnikey.keyboard.ui.IconView
import com.omnikey.keyboard.ui.Icons

/** Gboard's "Text editing" panel: arrow pad with Select, plus select all, copy, paste, home/end, undo/redo. */
class ToolsPanel(host: OmniKeyService) : Panel(host) {

    private var selecting = false
    private val shift get() = if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
    private val ctrl = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON

    override fun build(): View {
        val root = Ui.column(ctx)
        val grid = GridLayout(ctx).apply { columnCount = 4; rowCount = 4; setPadding(dp(4f), dp(4f), dp(4f), 0) }

        fun cell(row: Int, col: Int, icon: String?, label: String?, accent: Boolean = false, repeat: Boolean = false, action: () -> Unit) {
            val bg = if (accent) t.accent else if (col == 3) t.specialKey else t.key
            val fg = if (accent) t.onAccent else t.text
            val v = Ui.column(ctx).apply {
                gravity = Gravity.CENTER
                background = Ui.ripple(Ui.rounded(bg, dp(10f).toFloat()), t)
                if (icon != null) addView(IconView(ctx, icon, fg, 0, 22f), LinearLayout.LayoutParams(dp(28f), dp(26f)))
                if (label != null) addView(TextView(ctx).apply {
                    text = label; setTextColor(fg); textSize = 12f; gravity = Gravity.CENTER; maxLines = 1
                })
                if (repeat) Repeater(this) { action() } else setOnClickListener { host.feedback(); action() }
            }
            grid.addView(v, GridLayout.LayoutParams(GridLayout.spec(row, 1f), GridLayout.spec(col, 1f)).apply {
                width = 0; height = 0
                setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
            })
        }

        fun arrow(code: Int) = host.sendKey(code, shift)

        cell(0, 0, Icons.UNDO, "Undo") { host.sendKey(KeyEvent.KEYCODE_Z, ctrl) }
        cell(0, 1, Icons.UP, null, repeat = true) { arrow(KeyEvent.KEYCODE_DPAD_UP) }
        cell(0, 2, Icons.REDO, "Redo") { host.sendKey(KeyEvent.KEYCODE_Z, ctrl or KeyEvent.META_SHIFT_ON) }
        cell(0, 3, null, "Select all") { host.contextAction(android.R.id.selectAll) }

        cell(1, 0, Icons.LEFT, null, repeat = true) { arrow(KeyEvent.KEYCODE_DPAD_LEFT) }
        cell(1, 1, null, if (selecting) "Selecting" else "Select", accent = selecting) {
            selecting = !selecting; host.showPanel("tools")
        }
        cell(1, 2, Icons.RIGHT, null, repeat = true) { arrow(KeyEvent.KEYCODE_DPAD_RIGHT) }
        cell(1, 3, Icons.COPY, "Copy") { host.contextAction(android.R.id.copy); selecting = false; host.toast("Copied") }

        cell(2, 0, Icons.HOME, null) { host.sendKey(KeyEvent.KEYCODE_MOVE_HOME, shift) }
        cell(2, 1, Icons.DOWN, null, repeat = true) { arrow(KeyEvent.KEYCODE_DPAD_DOWN) }
        cell(2, 2, Icons.END, null) { host.sendKey(KeyEvent.KEYCODE_MOVE_END, shift) }
        cell(2, 3, Icons.CLIPBOARD, "Paste") { host.contextAction(android.R.id.paste) }

        cell(3, 0, null, "Cut") { host.contextAction(android.R.id.cut); selecting = false }
        cell(3, 1, null, "◀ word", repeat = true) { host.sendKey(KeyEvent.KEYCODE_DPAD_LEFT, ctrl or shift) }
        cell(3, 2, null, "word ▶", repeat = true) { host.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT, ctrl or shift) }
        cell(3, 3, Icons.BACKSPACE, null, repeat = true) { host.sendKey(KeyEvent.KEYCODE_DEL) }

        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(bottomBar(withDelete = false))
        return root
    }

    override fun onHidden() { selecting = false }

    /** Hold to repeat, like Gboard's arrow keys. */
    private inner class Repeater(view: View, private val action: () -> Unit) {
        private val runnable = object : Runnable {
            override fun run() { action(); view.postDelayed(this, 70) }
        }
        init {
            view.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        host.feedback(); action(); v.isPressed = true
                        v.postDelayed(runnable, 400)
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        v.removeCallbacks(runnable); v.isPressed = false
                    }
                }
                true
            }
        }
    }
}
