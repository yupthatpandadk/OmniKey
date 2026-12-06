package com.omnikey.keyboard.panels

import android.text.TextUtils
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omnikey.keyboard.OmniKeyService

/** Clipboard history with pins. Pinned items double as saved snippets. */
class ClipboardPanel(host: OmniKeyService) : Panel(host) {

    private var pinnedOnly = false

    override fun build(): View {
        val root = Ui.column(ctx)
        val tabs = Ui.row(ctx).apply { setPadding(dp(6f), dp(4f), dp(6f), dp(4f)) }
        tabs.addView(Ui.chip(ctx, t, "📋 All", selected = !pinnedOnly) { pinnedOnly = false; host.showPanel("clipboard") })
        tabs.addView(Ui.chip(ctx, t, "📌 Pinned", selected = pinnedOnly) { pinnedOnly = true; host.showPanel("clipboard") })
        tabs.addView(Ui.chip(ctx, t, "＋ New pin") {
            host.startInternalInput("Text to pin (address, email, reply…)") { text ->
                if (text.isBlank()) return@startInternalInput
                pinnedOnly = true
                // Then an optional name for it
                val id = host.clipStore.addPinned(text) ?: return@startInternalInput
                host.showPanel("clipboard")
                host.startInternalInput("Name it (optional), e.g. My email") { name ->
                    host.clipStore.rename(id, name)
                    host.showPanel("clipboard")
                }
            }
        })
        tabs.addView(Ui.chip(ctx, t, "🧹 Clear") {
            host.clipStore.clearUnpinned(); host.toast("Cleared (pinned items kept)"); host.showPanel("clipboard")
        })
        root.addView(Ui.hScroll(ctx, tabs))

        val items = if (pinnedOnly) host.clipStore.pinned() else host.clipStore.all()
        val body = FrameLayout(ctx)
        if (!host.prefs.clipboardHistory && !pinnedOnly) {
            body.addView(empty("Clipboard history is off. Turn it on in OmniKey settings."))
        } else if (items.isEmpty()) {
            body.addView(empty(if (pinnedOnly) "Pin things you paste often — they stay here forever." else "Things you copy will show up here."))
        } else {
            body.addView(RecyclerView(ctx).apply {
                layoutManager = LinearLayoutManager(ctx)
                adapter = Adapter(items)
            })
        }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(bottomBar())
        return root
    }

    private fun empty(msg: String) = Ui.label(ctx, t, msg, 14f, t.hint).apply {
        gravity = Gravity.CENTER; setPadding(dp(24f), dp(24f), dp(24f), dp(24f))
        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private inner class Adapter(val items: List<Clip>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val row = Ui.row(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(dp(6f), dp(3f), dp(6f), dp(3f))
                }
                setPadding(dp(12f), dp(8f), dp(4f), dp(8f))
                background = Ui.ripple(Ui.rounded(t.key, dp(10f).toFloat()), t)
            }
            return object : RecyclerView.ViewHolder(row) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val clip = items[position]
            val row = holder.itemView as LinearLayout
            row.removeAllViews()
            val texts = Ui.column(ctx)
            if (clip.name != null) texts.addView(TextView(ctx).apply {
                text = clip.name
                setTextColor(t.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            // A named pin shows only its name; tapping still pastes the hidden text.
            if (clip.name == null) texts.addView(TextView(ctx).apply {
                text = clip.text
                setTextColor(t.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            })
            texts.addView(Ui.label(ctx, t, (if (clip.pinned) "📌 " else "") +
                DateUtils.getRelativeTimeSpanString(clip.time), 11f, t.hint))
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (clip.pinned) row.addView(small("✏️") { rename(clip) })
            row.addView(small(if (clip.pinned) "📍" else "📌") { host.clipStore.togglePin(clip.id); host.showPanel("clipboard") })
            row.addView(small("🗑") { host.clipStore.delete(clip.id); host.showPanel("clipboard") })
            row.setOnClickListener { host.feedback(); host.commitFromPanel(clip.text) }
            row.setOnLongClickListener { if (clip.pinned) rename(clip); true }
        }
    }

    /** Give a pinned item its own name, e.g. "My address". Empty name = show the text. */
    private fun rename(clip: Clip) {
        host.startInternalInput("Name for this pin, e.g. My address", clip.name.orEmpty()) { name ->
            host.clipStore.rename(clip.id, name)
            host.showPanel("clipboard")
        }
    }

    private fun small(label: String, onClick: () -> Unit) = TextView(ctx).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(42f), dp(42f))
        background = Ui.ripple(Ui.rounded(0, dp(21f).toFloat()), t)
        setOnClickListener { host.feedback(); onClick() }
    }
}
