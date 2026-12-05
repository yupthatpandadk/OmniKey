package com.omnikey.keyboard.panels

import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.omnikey.keyboard.OmniKeyService

/** :-) Text emoticons, like Gboard's emoticon tab. */
class EmoticonsPanel(host: OmniKeyService) : Panel(host) {
    private val items = listOf(
        ":-)", ":-(", ";-)", ":-D", ":-P", ":-O", ":-*", ":'(", "<3", "</3", "xD", "^_^",
        "^^", "-_-", "o_O", "O_o", ">_<", "T_T", "¯\\_(ツ)_/¯", "(╯°□°)╯︵ ┻━┻", "┬─┬ノ( º _ ºノ)", "( ͡° ͜ʖ ͡°)",
        "ʕ•ᴥ•ʔ", "(◕‿◕)", "(づ｡◕‿‿◕｡)づ", "(ノ◕ヮ◕)ノ*:･ﾟ✧", "ಠ_ಠ", "(•_•)", "( •_•)>⌐■-■", "(⌐■_■)",
        "(≧▽≦)", "(｡♥‿♥｡)", "(╥﹏╥)", "(っ˘ω˘ς )", "♪~ ᕕ(ᐛ)ᕗ", "ᕦ(ò_óˇ)ᕤ", "(ง'̀-'́)ง", "(¬‿¬)",
    )

    override fun build(): View {
        val root = Ui.column(ctx)
        val grid = GridLayout(ctx).apply { columnCount = 3; setPadding(dp(6f), dp(6f), dp(6f), dp(6f)) }
        items.forEach { e ->
            grid.addView(TextView(ctx).apply {
                text = e
                setTextColor(t.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER
                maxLines = 1
                background = Ui.ripple(Ui.rounded(t.key, dp(10f).toFloat()), t)
                setOnClickListener { host.feedback(); host.commitFromPanel(e) }
            }, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; height = dp(44f)
                setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
            })
        }
        root.addView(ScrollView(ctx).apply { addView(grid) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(mediaBar("emoticons"))
        return root
    }
}
