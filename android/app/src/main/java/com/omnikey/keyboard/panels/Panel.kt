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

    /** Standard bottom bar: ABC on the left, extra buttons, ⌫ on the right. */
    protected fun bottomBar(vararg extra: Pair<String, () -> Unit>, withDelete: Boolean = true): LinearLayout =
        Ui.row(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46f))
            addView(Ui.iconButton(ctx, t, "ABC", 1.3f) { host.feedback(); host.backToKeyboard() })
            extra.forEach { (label, action) -> addView(Ui.iconButton(ctx, t, label) { host.feedback(); action() }) }
            if (withDelete) addView(Ui.iconButton(ctx, t, "⌫", 1.3f) {
                host.feedback()
                host.sendKey(android.view.KeyEvent.KEYCODE_DEL)
            })
        }
}
