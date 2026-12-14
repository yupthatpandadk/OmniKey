package com.omnikey.keyboard.panels

import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.omnikey.keyboard.OmniKeyService
import com.omnikey.keyboard.ui.IconView
import com.omnikey.keyboard.ui.Icons

/** ⊞ All of OmniKey's tools in one grid, like Gboard's menu. */
class MorePanel(host: OmniKeyService) : Panel(host) {

    override fun build(): View {
        val root = Ui.column(ctx)
        val items = listOf(
            item(Icons.EMOJI, "Emoji") { host.showPanel("emoji") },
            item("GIF", "GIFs & stickers") { host.showPanel("gif") },
            item(Icons.CLIPBOARD, "Clipboard") { host.showPanel("clipboard") },
            item(Icons.SPARKLE, "AI write") { host.showPanel("ai") },
            item(Icons.CHAT, "AI chat") { host.showPanel("chat") },
            item(Icons.TRANSLATE, "Translate") { host.showPanel("translate") },
            item(Icons.TOOLS, "Text editing") { host.showPanel("tools") },
            item(Icons.MIC, "Voice typing") { host.showPanel("voice") },
            item(Icons.ONE_HAND, "One-handed") { cycleOneHanded() },
            item(Icons.FLOAT, if (host.prefs.floating) "Dock" else "Floating") { host.toggleFloating() },
            item(Icons.SETTINGS, "Settings") { host.openSettings() },
        )
        val grid = GridLayout(ctx).apply { columnCount = 4; setPadding(dp(6f), dp(6f), dp(6f), 0) }
        items.forEach { (icon, label, action) ->
            val cell = Ui.column(ctx).apply {
                gravity = Gravity.CENTER
                background = Ui.ripple(Ui.rounded(0, dp(14f).toFloat()), t)
                setPadding(0, dp(8f), 0, dp(6f))
                setOnClickListener { host.feedback(); action() }
            }
            val iconView: View = if (icon == "GIF") TextView(ctx).apply {
                text = "GIF"; setTextColor(t.text); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER
                background = Ui.rounded(t.specialKey, dp(22f).toFloat())
            } else IconView(ctx, icon, t.text, t.specialKey, 22f)
            cell.addView(iconView, LinearLayout.LayoutParams(dp(46f), dp(46f)))
            cell.addView(Ui.label(ctx, t, label, 11f, t.text).apply { gravity = Gravity.CENTER; maxLines = 1 },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
            grid.addView(cell, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0
            })
        }
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(bottomBar())
        return root
    }

    private fun item(icon: String, label: String, action: () -> Unit) = Triple(icon, label, action)

    private fun cycleOneHanded() {
        host.prefs.oneHanded = when (host.prefs.oneHanded) { "off" -> "left"; "left" -> "right"; else -> "off" }
        host.refreshLook()
        host.backToKeyboard()
    }
}
