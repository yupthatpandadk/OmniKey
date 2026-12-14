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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omnikey.keyboard.OmniKeyService
import com.omnikey.keyboard.ui.IconView
import com.omnikey.keyboard.ui.Icons

/**
 * Two tabs:
 *  • Clipboard – what you copied recently, as a grid of cards (pins are not shown here).
 *  • Pinned – your saved texts as a clean list with names, ready to paste.
 * Tap = paste. Long-press = select (pin/unpin, rename, copy, delete).
 */
class ClipboardPanel(host: OmniKeyService) : Panel(host) {

    private var pinnedTab = false
    private var selectedId: Long? = null

    override fun build(): View {
        val root = Ui.column(ctx)
        root.addView(topBar())

        val all = host.clipStore.all()
        if (selectedId != null && all.none { it.id == selectedId }) selectedId = null
        val body = FrameLayout(ctx)
        if (pinnedTab) buildPinned(body, all.filter { it.pinned }) else buildClipboard(body, all.filter { !it.pinned })
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(if (selectedId != null) actionBar() else bottomBar())
        return root
    }

    override fun onHidden() { selectedId = null }

    // ---------------------------------------------------------------- tabs: Clipboard | Pinned

    private fun topBar(): View = Ui.row(ctx).apply {
        setPadding(dp(8f), dp(6f), dp(6f), dp(4f))
        val tabs = Ui.row(ctx).apply { background = Ui.rounded(t.key, dp(22f).toFloat()); setPadding(dp(3f), dp(3f), dp(3f), dp(3f)) }
        val pinCount = host.clipStore.pinned().size
        listOf(false to "Clipboard", true to "Pinned${if (pinCount > 0) "  $pinCount" else ""}").forEach { (pin, label) ->
            val on = pinnedTab == pin
            tabs.addView(Ui.row(ctx).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14f), 0, dp(16f), 0)
                background = Ui.rounded(if (on) t.accent else 0, dp(19f).toFloat())
                addView(IconView(ctx, if (pin) Icons.PIN else Icons.CLIPBOARD, if (on) t.onAccent else t.text, 0, 16f),
                    LinearLayout.LayoutParams(dp(20f), dp(20f)))
                addView(TextView(ctx).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(if (on) t.onAccent else t.text)
                    if (on) setTypeface(typeface, Typeface.BOLD)
                    setPadding(dp(6f), 0, 0, 0)
                })
                setOnClickListener { host.feedback(); pinnedTab = pin; selectedId = null; host.showPanel("clipboard") }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38f)))
        }
        addView(tabs)
        addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        if (pinnedTab) addView(iconButton(Icons.PLUS) { newPin() })
        else addView(iconButton(Icons.DELETE) {
            host.clipStore.clearUnpinned(); host.toast("Clipboard cleared — pins are kept"); host.showPanel("clipboard")
        })
    }

    private fun iconButton(icon: String, size: Float = 22f, onClick: () -> Unit) =
        IconView(ctx, icon, t.text, 0, size).apply {
            background = Ui.ripple(Ui.rounded(0, dp(20f).toFloat()), t)
            setOnClickListener { host.feedback(); onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(42f), dp(42f))
        }

    // ---------------------------------------------------------------- Clipboard tab: grid of recent copies

    private fun buildClipboard(body: FrameLayout, clips: List<Clip>) {
        when {
            !host.prefs.clipboardHistory ->
                body.addView(empty(Icons.CLIPBOARD, "Clipboard history is off", "Turn it on in OmniKey settings → Clipboard."))
            clips.isEmpty() ->
                body.addView(empty(Icons.CLIPBOARD, "Nothing copied yet", "Text you copy shows up here. Long-press a card to pin it."))
            else -> body.addView(RecyclerView(ctx).apply {
                layoutManager = GridLayoutManager(ctx, 2)
                setPadding(dp(6f), dp(2f), dp(6f), dp(4f))
                clipToPadding = false
                adapter = SimpleAdapter(clips.size, { parent ->
                    FrameLayout(parent.context).apply {
                        layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(86f)).apply {
                            setMargins(dp(3f), dp(3f), dp(3f), dp(3f))
                        }
                    }
                }) { v, i -> bindClipCard(v as FrameLayout, clips[i]) }
            })
        }
    }

    private fun bindClipCard(card: FrameLayout, clip: Clip) {
        card.removeAllViews()
        val selected = clip.id == selectedId
        card.background = Ui.ripple(
            Ui.rounded(if (selected) ColorUtils.blendARGB(t.key, t.accent, 0.18f) else t.key, dp(16f).toFloat(),
                if (selected) t.accent else null, if (selected) dp(2f) else 0), t
        )
        val col = Ui.column(ctx).apply { setPadding(dp(14f), dp(10f), dp(12f), dp(8f)) }
        col.addView(TextView(ctx).apply {
            text = clip.text.replace(Regex("\\s+"), " ").trim()
            setTextColor(t.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(Ui.label(ctx, t, DateUtils.getRelativeTimeSpanString(clip.time).toString(), 11f, t.hint).apply { maxLines = 1 })
        card.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        wireTapAndSelect(card, clip, selected)
    }

    // ---------------------------------------------------------------- Pinned tab: named list

    private fun buildPinned(body: FrameLayout, pins: List<Clip>) {
        if (pins.isEmpty()) {
            body.addView(empty(Icons.PIN, "No pins yet",
                "Save texts you paste often – your address, email, a reply. Tap + to add one, or long-press something in Clipboard."))
            return
        }
        body.addView(RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            setPadding(dp(8f), dp(2f), dp(8f), dp(4f))
            clipToPadding = false
            adapter = SimpleAdapter(pins.size, { parent ->
                Ui.row(parent.context).apply {
                    layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60f)).apply {
                        setMargins(0, dp(3f), 0, dp(3f))
                    }
                }
            }) { v, i -> bindPinRow(v as LinearLayout, pins[i]) }
        })
    }

    private fun bindPinRow(row: LinearLayout, clip: Clip) {
        row.removeAllViews()
        val selected = clip.id == selectedId
        row.setPadding(dp(10f), 0, dp(4f), 0)
        row.background = Ui.ripple(
            Ui.rounded(if (selected) ColorUtils.blendARGB(t.key, t.accent, 0.18f) else t.key, dp(18f).toFloat(),
                if (selected) t.accent else null, if (selected) dp(2f) else 0), t
        )
        // Round badge with the first letter (or a pin)
        val badgeText = (clip.name ?: clip.text).trim().firstOrNull { it.isLetterOrDigit() }?.uppercase()
        row.addView(FrameLayout(ctx).apply {
            background = Ui.rounded(ColorUtils.setAlphaComponent(t.accent, 60), dp(18f).toFloat())
            if (badgeText != null) addView(TextView(ctx).apply {
                text = badgeText; setTextColor(t.accent); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(typeface, Typeface.BOLD); gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            else addView(IconView(ctx, Icons.PIN, t.accent, 0, 18f),
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }, LinearLayout.LayoutParams(dp(36f), dp(36f)))

        val texts = Ui.column(ctx).apply { setPadding(dp(12f), 0, dp(8f), 0); gravity = Gravity.CENTER_VERTICAL }
        texts.addView(TextView(ctx).apply {
            // Named pins show only their name; the text stays hidden until pasted
            text = clip.name ?: clip.text.replace(Regex("\\s+"), " ").trim()
            setTextColor(t.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            if (clip.name != null) setTypeface(typeface, Typeface.BOLD)
            maxLines = if (clip.name != null) 1 else 2
            ellipsize = TextUtils.TruncateAt.END
        })
        if (clip.name != null) texts.addView(Ui.label(ctx, t, "Tap to paste", 11f, t.hint))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        row.addView(IconView(ctx, Icons.EDIT, t.hint, 0, 18f).apply {
            background = Ui.ripple(Ui.rounded(0, dp(20f).toFloat()), t)
            setOnClickListener { host.feedback(); rename(clip) }
        }, LinearLayout.LayoutParams(dp(42f), dp(42f)))
        wireTapAndSelect(row, clip, selected)
    }

    private fun wireTapAndSelect(v: View, clip: Clip, selected: Boolean) {
        v.setOnClickListener {
            host.feedback()
            if (selectedId != null) { selectedId = if (selected) null else clip.id; host.showPanel("clipboard") }
            else host.commitFromPanel(clip.text)
        }
        v.setOnLongClickListener { host.feedback(); selectedId = clip.id; host.showPanel("clipboard"); true }
    }

    // ---------------------------------------------------------------- selection actions

    private fun actionBar(): View {
        val clip = host.clipStore.all().firstOrNull { it.id == selectedId } ?: return bottomBar()
        return Ui.row(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54f))
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            fun action(icon: String, label: String, onClick: () -> Unit) {
                addView(Ui.column(ctx).apply {
                    gravity = Gravity.CENTER
                    background = Ui.ripple(Ui.rounded(t.specialKey, dp(14f).toFloat()), t)
                    addView(IconView(ctx, icon, t.text, 0, 18f), LinearLayout.LayoutParams(dp(22f), dp(22f)))
                    addView(Ui.label(ctx, t, label, 10f, t.text))
                    setOnClickListener { host.feedback(); onClick() }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(3f), 0, dp(3f), 0) })
            }
            action(Icons.CLOSE, "Cancel") { selectedId = null; host.showPanel("clipboard") }
            action(Icons.PIN, if (clip.pinned) "Unpin" else "Pin") {
                host.clipStore.togglePin(clip.id); selectedId = null
                host.toast(if (clip.pinned) "Moved to Clipboard" else "📌 Pinned"); host.showPanel("clipboard")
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
            pinnedTab = true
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
        setPadding(dp(28f), dp(8f), dp(28f), dp(8f))
        addView(FrameLayout(ctx).apply {
            background = Ui.rounded(t.key, dp(28f).toFloat())
            addView(IconView(ctx, icon, t.hint, 0, 26f), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }, LinearLayout.LayoutParams(dp(56f), dp(56f)))
        addView(Ui.label(ctx, t, title, 15f, t.text).apply {
            gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(10f), 0, dp(2f))
        })
        addView(Ui.label(ctx, t, text, 13f, t.hint).apply { gravity = Gravity.CENTER })
        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    /** Minimal adapter: create a view, then fill it for each position. */
    private class SimpleAdapter(
        private val count: Int,
        private val create: (ViewGroup) -> View,
        private val bind: (View, Int) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = count
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(create(parent)) {}
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = bind(holder.itemView, position)
    }
}
