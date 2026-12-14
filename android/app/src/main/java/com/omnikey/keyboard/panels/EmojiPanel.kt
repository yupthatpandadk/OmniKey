package com.omnikey.keyboard.panels

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omnikey.keyboard.OmniKeyService

class EmojiPanel(host: OmniKeyService) : Panel(host) {

    private var category = "Smileys"
    private var searchQuery: String? = null
    private val sp get() = host.getSharedPreferences("emoji", Context.MODE_PRIVATE)

    private fun recents(): List<String> = sp.getString("recent", "")!!.split('\u0001').filter { it.isNotEmpty() }
    private fun addRecent(e: String) {
        val list = (listOf(e) + recents().filter { it != e }).take(40)
        sp.edit().putString("recent", list.joinToString("\u0001")).apply()
    }

    override fun build(): View {
        EmojiData.ensureLoaded(host)
        val root = Ui.column(ctx)
        val title = Ui.label(ctx, t, "", 13f, t.hint).apply { setPadding(dp(12f), dp(6f), 0, dp(2f)) }
        val grid = RecyclerView(ctx).apply {
            layoutManager = GridLayoutManager(ctx, 8)
            setHasFixedSize(true)
        }
        val tabs = Ui.row(ctx)

        fun show(list: List<String>, heading: String) {
            title.text = heading
            grid.adapter = EmojiAdapter(list)
        }

        fun refresh() {
            val q = searchQuery
            when {
                q != null -> {
                    val words = q.lowercase().split(' ').filter { it.isNotBlank() }
                    val found = EmojiData.keywords.filter { (_, kw) -> words.all { kw.contains(it) } }.keys.toList()
                    show(found, if (found.isEmpty()) "No emoji for “$q”" else "Results for “$q”")
                }
                category == "Recent" -> {
                    val r = recents()
                    show(r, if (r.isEmpty()) "Emoji you use will show up here" else "Recently used")
                }
                else -> show(EmojiData.emoji[category].orEmpty(), category)
            }
            tabs.removeAllViews()
            val all = listOf("🕘" to "Recent") + EmojiData.categories
            all.forEach { (icon, name) ->
                val selected = searchQuery == null && name == category
                tabs.addView(TextView(ctx).apply {
                    text = icon
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                    gravity = Gravity.CENTER
                    background = Ui.rounded(if (selected) t.accent else 0, dp(20f).toFloat())
                    setOnClickListener { host.feedback(); searchQuery = null; category = name; refresh() }
                }, LinearLayout.LayoutParams(dp(42f), dp(40f)).apply { marginEnd = dp(2f) })
            }
        }

        // Top row like Gboard: search pill, then category tabs
        val search = Ui.row(ctx).apply {
            setPadding(dp(12f), 0, dp(16f), 0)
            background = Ui.ripple(Ui.rounded(t.key, dp(20f).toFloat()), t)
            addView(com.omnikey.keyboard.ui.IconView(ctx, com.omnikey.keyboard.ui.Icons.SEARCH, t.text, 0, 20f),
                LinearLayout.LayoutParams(dp(24f), dp(24f)))
            addView(Ui.label(ctx, t, searchQuery ?: "Search", 15f, t.hint).apply { setPadding(dp(8f), 0, 0, 0); maxLines = 1 })
            setOnClickListener {
                host.startInternalInput("Search emoji (e.g. heart, party)") { q ->
                    searchQuery = q.ifBlank { null }
                    host.showPanel("emoji")
                }
            }
        }
        val top = Ui.row(ctx).apply { setPadding(dp(6f), dp(6f), dp(6f), dp(2f)) }
        top.addView(search, LinearLayout.LayoutParams(dp(130f), dp(40f)).apply { marginEnd = dp(6f) })
        top.addView(Ui.hScroll(ctx, tabs), LinearLayout.LayoutParams(0, dp(40f), 1f))
        root.addView(top)
        root.addView(title)
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(mediaBar("emoji"))
        if (recents().isNotEmpty() && searchQuery == null && category == "Smileys") category = "Recent"
        refresh()
        return root
    }

    /** Long-press: pick a skin tone; it is remembered for this emoji. */
    private fun showTones(anchor: View, base: String) {
        host.feedback()
        val row = Ui.row(ctx).apply {
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            background = Ui.rounded(t.specialKey, dp(16f).toFloat())
            elevation = dp(6f).toFloat()
        }
        val popup = android.widget.PopupWindow(row, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        val current = SkinTones.saved(host, base)
        SkinTones.tones.forEach { tone ->
            val e = SkinTones.apply(base, tone)
            row.addView(TextView(ctx).apply {
                text = e
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
                gravity = Gravity.CENTER
                background = Ui.rounded(if (tone == current) t.accent else 0, dp(12f).toFloat())
                setOnClickListener {
                    host.feedback()
                    SkinTones.save(host, base, tone)
                    host.commitFromPanel(e)
                    addRecent(base)
                    popup.dismiss()
                    host.showPanel("emoji")
                }
            }, LinearLayout.LayoutParams(dp(48f), dp(52f)))
        }
        popup.isOutsideTouchable = true
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val xOff = (anchor.width - row.measuredWidth) / 2
        popup.showAsDropDown(anchor, xOff, -anchor.height - row.measuredHeight - dp(4f))
    }

    /** Tiny triangle in the bottom-right corner. */
    private class TonesMark(private val color: Int, private val size: Float) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            paint.color = color
            val p = android.graphics.Path().apply {
                moveTo(b.right - size * 1.6f, b.bottom - size * 0.6f)
                lineTo(b.right - size * 0.6f, b.bottom - size * 0.6f)
                lineTo(b.right - size * 0.6f, b.bottom - size * 1.6f)
                close()
            }
            canvas.drawPath(p, paint)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    override fun onHidden() { /* keep category; clear search next time */ }

    private inner class EmojiAdapter(val items: List<String>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val tv = TextView(parent.context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 29f)
                gravity = Gravity.CENTER
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48f))
                background = Ui.ripple(Ui.rounded(0, dp(8f).toFloat()), t)
            }
            return object : RecyclerView.ViewHolder(tv) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val base = items[position]
            val toned = SkinTones.supports(base)
            val shown = if (toned) SkinTones.withSaved(host, base) else base
            (holder.itemView as TextView).apply {
                text = shown
                // Small corner mark on emoji that have skin tones, like Gboard
                foreground = if (toned) TonesMark(t.hint, dp(5f).toFloat()) else null
                setOnClickListener {
                    host.feedback()
                    host.commitFromPanel(shown)
                    addRecent(base)
                    searchQuery = null
                }
                setOnLongClickListener { v ->
                    if (toned) { showTones(v, base); true } else false
                }
            }
        }
    }
}
