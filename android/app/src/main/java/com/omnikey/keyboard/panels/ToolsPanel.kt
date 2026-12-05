package com.omnikey.keyboard.panels

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.omnikey.keyboard.OmniKeyService

/** Cursor pad, selection, copy/paste, undo and layout switches. */
class ToolsPanel(host: OmniKeyService) : Panel(host) {

    private var selecting = false

    override fun build(): View {
        val root = Ui.column(ctx).apply { setPadding(dp(4f), dp(4f), dp(4f), 0) }

        fun arrow(code: Int) {
            host.sendKey(code, if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        }

        val rows = listOf(
            listOf(
                "⇤ Start" to { arrow(KeyEvent.KEYCODE_MOVE_HOME) },
                "▲" to { arrow(KeyEvent.KEYCODE_DPAD_UP) },
                "End ⇥" to { arrow(KeyEvent.KEYCODE_MOVE_END) },
                "Select all" to { host.contextAction(android.R.id.selectAll) },
            ),
            listOf(
                "◀" to { arrow(KeyEvent.KEYCODE_DPAD_LEFT) },
                (if (selecting) "✋ Selecting" else "✋ Select") to { selecting = !selecting; host.showPanel("tools") },
                "▶" to { arrow(KeyEvent.KEYCODE_DPAD_RIGHT) },
                "Copy" to { host.contextAction(android.R.id.copy); host.toast("Copied") },
            ),
            listOf(
                "◀ word" to { wordJump(left = true) },
                "▼" to { arrow(KeyEvent.KEYCODE_DPAD_DOWN) },
                "word ▶" to { wordJump(left = false) },
                "Cut" to { host.contextAction(android.R.id.cut) },
            ),
            listOf(
                "↶ Undo" to { host.sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON) },
                "↷ Redo" to { host.sendKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_SHIFT_ON) },
                "⌦ Del" to { host.sendKey(KeyEvent.KEYCODE_FORWARD_DEL) },
                "Paste" to { host.contextAction(android.R.id.paste) },
            ),
            listOf(
                oneHandedLabel() to { cycleOneHanded() },
                (if (host.prefs.numberRow) "Number row ✓" else "Number row") to {
                    host.prefs.sp.edit().putBoolean(com.omnikey.keyboard.Prefs.K_NUMBER_ROW, !host.prefs.numberRow).apply()
                    host.refreshLook(); host.showPanel("tools")
                },
                "⌨ Switch" to {
                    (host.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                        .showInputMethodPicker()
                },
            ),
        )
        rows.forEach { row ->
            val line = Ui.row(ctx)
            row.forEach { (label, action) ->
                line.addView(Ui.iconButton(ctx, t, label) { host.feedback(); action() })
            }
            root.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        root.addView(bottomBar())
        return root
    }

    /** Ctrl+arrow jumps a whole word in most editors. */
    private fun wordJump(left: Boolean) {
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or
            (if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        host.sendKey(if (left) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, meta)
    }

    private fun oneHandedLabel() = when (host.prefs.oneHanded) {
        "left" -> "One-hand ◧"
        "right" -> "One-hand ◨"
        else -> "One-hand off"
    }

    private fun cycleOneHanded() {
        host.prefs.oneHanded = when (host.prefs.oneHanded) { "off" -> "left"; "left" -> "right"; else -> "off" }
        host.refreshLook()
        host.showPanel("tools")
    }
}
