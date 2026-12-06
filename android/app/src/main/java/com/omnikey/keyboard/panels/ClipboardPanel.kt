package com.omnikey.keyboard.panels

import android.graphics.Typeface
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omnikey.keyboard.OmniKeyService
import com.omnikey.keyboard.ui.IconView
import com.omnikey.keyboard.ui.Icons

/**
 * Gboard-style clipboard: a grid of cards, pinned items first.
 * Tap a card to paste. Long-press to select it, then rename, pin/unpin, copy or delete.
 */
class ClipboardPanel(host: OmniKeyService) : Panel(host) {

    private var pinnedOnly = false
    private var selectedId: Long? = null

    private sealed class Row {
        data class Header(val title: String, val icon: String?) : Row()
        data class Card(val clip: Clip) : Row()
    }

    override fun build(): View {
        val root = Ui.column(ctx)
        root.addView(topBar())

        val all = host.clipStore.all()
        val pins = all.filter { it.pinned }
        val recent = all.filter { !it.pinned }
        val rows = mutableListOf<Row>()
        if (pinnedOnly) {
            pins.forEach { rows += Row.Card(it) }
        } else {
            if (pins.isNotEmpty()) {
                rows += Row.Header("Pinned", Icons.PIN)
                pins.forEach { rows += Row.Card(it) }
            }
            if (recent.isNotEmpty() && host.prefs.clipboardHistory) {
                if (pins.isNotEmpty()) rows += Row.Header("Recent", null)
                recent.forEach { rows += Row.Card(it) }
            }
        }
        if (selectedId != null && all.none { it.id == selectedId }) selectedId = null

        val body = FrameLayout(ctx)
        when {
            !host.prefs.clipboardHistory && !pinnedOnly && pins.isEmpty() ->
                body.addView(empty(Icons.CLIPBOARD, "Clipboard history is off", "Turn it on in OmniKey settings → Clipboard."))
            rows.isEmpty() && pinnedOnly ->
                body.addView(empty(Icons.PIN, "No pins yet", "Pin texts you paste often, like your address or email. Tap + to add one."))
            rows.isEmpty() ->
                body.addView(empty(Icons.CLIPBOARD, "Nothing copied yet", "Text you copy shows up here."))
            else -> body.addView(RecyclerView(ctx).apply {
                val glm = GridLayoutManager(ctx, 2)
                glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int) = if (rows[position] is Row.Header) 2 else 1
                }
                layoutManager = glm
                setPadding(dp(6f), 0, dp(6f), dp(4f))
                clipToPadding = false
                adapter = Adapter(rows)
            })
        }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(if (selectedId != null) actionBar() else bottomBar())
        return root
    }

    override fun onHidden() { selectedId = null }

    // ---------------------------------------------------------------- top bar: All | Pinned  ·  +  clear

    private fun topBar(): View = Ui.row(ctx).apply {
        setPadding(dp(8f), dp(6f), dp(6f), dp(4f))
        val tabs = Ui.row(ctx).apply { background = Ui.rounded(t.key, dp(20f).toFloat()); setPadding(dp(3f), dp(3f), dp(3f), dp(3f)) }
        listOf(false to "All", true to "Pinned").forEach { (pinTab, label) ->
            val on = pinnedOnly == pinTab
            tabs.addView(TextView(ctx).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(if (on) t.onAccent else t.text)
                if (on) setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(16f), 0, dp(16f), 0)
                background = Ui.rounded(if (on) t.accent else 0, dp(17f).toFloat())
                setOnClickListener { host.feedback(); pinnedOnly = pinTab; selectedId = null; host.showPanel("clipboard") }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34f)))
        }
        addView(tabs)
        addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        addView(iconButton(Icons.PLUS) { newPin() })
        addView(iconButton(Icons.CLEAR_ALL) {
            host.clipStore.clearUnpinned(); host.toast("Cleared — pins are kept"); host.showPanel("clipboard")
        })
    }

    private fun iconButton(icon: String, size: Float = 22f, onClick: () -> Unit) =
        IconView(ctx, icon, t.text, 0, size).apply {
            background = Ui.ripple(Ui.rounded(0, dp(20f).toFloat()), t)
            setOnClickListener { host.feedback(); onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f))
        }

    // ---------------------------------------------------------------- cards

    private inner class Adapter(val rows: List<Row>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = if (viewType == 0) Ui.row(parent.context).apply {
                setPadding(dp(8f), dp(8f), dp(8f), dp(2f))
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            } else FrameLayout(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(92f)).apply {
                    setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
                }
            }
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Header -> {
                    val v = holder.itemView as LinearLayout
                    v.removeAllViews()
                    row.icon?.let { v.addView(IconView(ctx, it, t.hint, 0, 14f), LinearLayout.LayoutParams(dp(18f), dp(18f))) }
                    v.addView(Ui.label(ctx, t, row.title, 13f, t.hint).apply { setPadding(dp(4f), 0, 0, 0) })
                }
                is Row.Card -> bindCard(holder.itemView as FrameLayout, row.clip)
            }
        }
    }

    private fun bindCard(card: FrameLayout, clip: Clip) {
        card.removeAllViews()
        val selected = clip.id == selectedId
        card.background = Ui.ripple(
            Ui.rounded(if (selected) ColorUtils.blendARGB(t.key, t.accent, 0.18f) else t.key, dp(14f).toFloat(),
                if (selected) t.accent else null, if (selected) dp(2f) else 0), t
        )
        val col = Ui.column(ctx).apply { setPadding(dp(12f), dp(10f), dp(12f), dp(8f)) }
        if (clip.name != null) {
            // Named pin: just the name, big and clear. Tapping still pastes the hidden text.
            col.addView(TextView(ctx).apply {
                text = clip.name
                setTextColor(t.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            col.addView(TextView(ctx).apply {
                text = clip.text.replace(Regex("\\s+"), " ")
                setTextColor(t.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        col.addView(Ui.label(ctx, t, DateUtils.getRelativeTimeSpanString(clip.time).toString(), 11f, t.hint).apply { maxLines = 1 })
        card.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (clip.pinned) {
            card.addView(IconView(ctx, Icons.PIN, t.accent, 0, 14f),
                FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4f), dp(4f), 0) })
        }
        card.setOnClickListener {
            host.feedback()
            if (selectedId != null) { selectedId = if (selected) null else clip.id; host.showPanel("clipboard") }
            else host.commitFromPanel(clip.text)
        }
        card.setOnLongClickListener { host.feedback(); selectedId = clip.id; host.showPanel("clipboard"); true }
    }

    // ---------------------------------------------------------------- selection actions

    private fun actionBar(): View {
        val clip = host.clipStore.all().firstOrNull { it.id == selectedId } ?: return bottomBar()
        return Ui.row(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52f))
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            fun action(icon: String, label: String, onClick: () -> Unit) {
                addView(Ui.column(ctx).apply {
                    gravity = Gravity.CENTER
                    background = Ui.ripple(Ui.rounded(t.specialKey, dp(12f).toFloat()), t)
                    addView(IconView(ctx, icon, t.text, 0, 18f), LinearLayout.LayoutParams(dp(22f), dp(22f)))
                    addView(Ui.label(ctx, t, label, 10f, t.text))
                    setOnClickListener { host.feedback(); onClick() }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(3f), 0, dp(3f), 0) })
            }
            action(Icons.CLOSE, "Cancel") { selectedId = null; host.showPanel("clipboard") }
            action(Icons.PIN, if (clip.pinned) "Unpin" else "Pin") {
                host.clipStore.togglePin(clip.id); host.showPanel("clipboard")
            }
            action(Icons.EDIT, "Rename") { rename(clip) }
            action(Icons.COPY, "Copy") { host.copyToClipboard(clip.text); host.toast("Copied") }
            action(Icons.DELETE, "Delete") { host.clipStore.delete(clip.id); selectedId = null; host.showPanel("clipboard") }
        }
    }

    /** Give a clip a name, e.g. "My address". Naming also pins it. Empty name = show the text. */
    private fun rename(clip: Clip) {
        host.startInternalInput("Name, e.g. My address", clip.name.orEmpty()) { name ->
            if (!clip.pinned && name.isNotBlank()) host.clipStore.togglePin(clip.id)
            host.clipStore.rename(clip.id, name)
            selectedId = null
            host.showPanel("clipboard")
        }
    }

    private fun newPin() {
        host.startInternalInput("Text to pin (address, email, reply…)") { text ->
            if (text.isBlank()) return@startInternalInput
            pinnedOnly = true
            val id = host.clipStore.addPinned(text) ?: return@startInternalInput
            host.showPanel("clipboard")
            host.startInternalInput("Name it (optional), e.g. My email") { name ->
                host.clipStore.rename(id, name)
                host.showPanel("clipboard")
            }
        }
    }

    private fun empty(icon: String, title: String, text: String) = Ui.column(ctx).apply {
        gravity = Gravity.CENTER
        setPadding(dp(24f), dp(8f), dp(24f), dp(8f))
        addView(IconView(ctx, icon, t.hint, 0, 30f), LinearLayout.LayoutParams(dp(40f), dp(40f)))
        addView(Ui.label(ctx, t, title, 15f, t.text).apply { gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD) })
        addView(Ui.label(ctx, t, text, 13f, t.hint).apply { gravity = Gravity.CENTER })
        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }
}
