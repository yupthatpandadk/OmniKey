package com.omnikey.keyboard.panels

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.omnikey.keyboard.OmniKeyService

/** A screen that replaces the keys (emoji, GIFs, clipboard, tools, AI). Rebuilt each time it opens. */
abstract class Panel(protected val host: OmniKeyService) {
    protected val ctx get() = host
    protected val t get() = host.kbTheme
    protected fun dp(v: Float) = host.dp(v)

    abstract fun build(): View
    open fun onHidden() {}

    /**
     * Gboard's media bar: ABC | 😊 emoji | GIF | stickers | :-) | ⌫.
     * [selected] is "emoji", "gif", "stickers" or "emoticons".
     */
    protected fun mediaBar(selected: String): LinearLayout = Ui.row(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48f))
        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        addView(android.widget.TextView(ctx).apply {
            text = "ABC"; setTextColor(t.text); textSize = 15f; gravity = android.view.Gravity.CENTER
            background = Ui.ripple(Ui.rounded(0, dp(20f).toFloat()), t)
            setOnClickListener { host.feedback(); host.backToKeyboard() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.1f))
        val I = com.omnikey.keyboard.ui.Icons
        listOf("emoji" to I.EMOJI, "gif" to "GIF", "stickers" to STICKER, "emoticons" to ":-)").forEach { (id, icon) ->
            val on = id == selected
            val cell = android.widget.FrameLayout(ctx).apply {
                background = Ui.ripple(Ui.rounded(if (on) t.accent else t.specialKey, dp(20f).toFloat()), t)
                setOnClickListener {
                    host.feedback()
                    when (id) {
                        "emoji" -> host.showPanel("emoji")
                        "gif" -> host.showGifs("gifs")
                        "stickers" -> host.showGifs("stickers")
                        else -> host.showPanel("emoticons")
                    }
                }
            }
            val color = if (on) t.onAccent else t.text
            if (icon == "GIF" || icon == ":-)") cell.addView(android.widget.TextView(ctx).apply {
                text = icon; setTextColor(color); textSize = 15f; gravity = android.view.Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            else cell.addView(com.omnikey.keyboard.ui.IconView(ctx, icon, color, 0, 22f),
                android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.3f).apply {
                marginStart = dp(3f); marginEnd = dp(3f)
            })
        }
        addView(com.omnikey.keyboard.ui.IconView(ctx, I.BACKSPACE, t.text, 0, 22f).apply {
            background = Ui.ripple(Ui.rounded(0, dp(20f).toFloat()), t)
            setOnClickListener { host.feedback(); host.sendKey(android.view.KeyEvent.KEYCODE_DEL) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.1f))
    }

    companion object {
        /** Sticker icon: a square with a peeled corner and a smile. */
        const val STICKER = "M18,3H6C4.34,3 3,4.34 3,6v12c0,1.66 1.34,3 3,3h9l6,-6V6c0,-1.66 -1.34,-3 -3,-3zM5,18V6c0,-0.55 0.45,-1 1,-1h12c0.55,0 1,0.45 1,1v8h-3c-1.1,0 -2,0.9 -2,2v3H6c-0.55,0 -1,-0.45 -1,-1zM9,10.5c0.83,0 1.5,-0.67 1.5,-1.5S9.83,7.5 9,7.5 7.5,8.17 7.5,9s0.67,1.5 1.5,1.5zM15,10.5c0.83,0 1.5,-0.67 1.5,-1.5S15.83,7.5 15,7.5 13.5,8.17 13.5,9s0.67,1.5 1.5,1.5zM8,12.5c0.6,1.5 2.2,2.5 4,2.5v-1.5c-1.1,0 -2.1,-0.4 -2.6,-1z"
    }

    /** Standard bottom bar: ABC on the left, extra buttons, ⌫ on the right. */
    protected fun bottomBar(vararg extra: Pair<String, () -> Unit>, withDelete: Boolean = true): LinearLayout =
        Ui.row(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48f))
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            fun pill(label: String, weight: Float, bg: Int, onClick: () -> Unit) = addView(android.widget.TextView(ctx).apply {
                text = label; setTextColor(t.text); textSize = 15f; gravity = android.view.Gravity.CENTER
                maxLines = 1
                background = Ui.ripple(Ui.rounded(bg, dp(20f).toFloat()), t)
                setOnClickListener { host.feedback(); onClick() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply { marginStart = dp(3f); marginEnd = dp(3f) })
            pill("ABC", 1.1f, t.specialKey) { host.backToKeyboard() }
            extra.forEach { (label, action) -> pill(label, 1.3f, t.key, action) }
            if (extra.isEmpty()) addView(View(ctx), LinearLayout.LayoutParams(0, 1, 2.5f))
            if (withDelete) addView(com.omnikey.keyboard.ui.IconView(ctx, com.omnikey.keyboard.ui.Icons.BACKSPACE, t.text, 0, 22f).apply {
                background = Ui.ripple(Ui.rounded(t.specialKey, dp(20f).toFloat()), t)
                setOnClickListener { host.feedback(); host.sendKey(android.view.KeyEvent.KEYCODE_DEL) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.1f).apply { marginStart = dp(3f); marginEnd = dp(3f) })
        }
}
