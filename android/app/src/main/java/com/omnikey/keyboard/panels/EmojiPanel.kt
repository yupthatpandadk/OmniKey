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

    private var category = "Recent"
    private var searchQuery: String? = null
    private val sp get() = host.getSharedPreferences("emoji", Context.MODE_PRIVATE)

    private fun recents(): List<String> = sp.getString("recent", "")!!.split('\u0001').filter { it.isNotEmpty() }
    private fun addRecent(e: String) {
        val list = (listOf(e) + recents().filter { it != e }).take(40)
        sp.edit().putString("recent", list.joinToString("\u0001")).apply()
    }

    /** A row in the emoji list: a section heading or one emoji. */
    private sealed class Item {
        data class Header(val title: String, val category: String) : Item()
        data class Emoji(val e: String) : Item()
    }

    override fun build(): View {
        EmojiData.ensureLoaded(host)
        val root = Ui.column(ctx)

        // Build one long list like Gboard: Recently used, then every category with a heading
        val items = mutableListOf<Item>()
        val headerPos = LinkedHashMap<String, Int>()
        val q = searchQuery
        if (q != null) {
            val words = q.lowercase().split(' ').filter { it.isNotBlank() }
            val found = EmojiData.keywords.filter { (_, kw) -> words.all { kw.contains(it) } }.keys
            items += Item.Header(if (found.isEmpty()) "No emoji for “$q”" else "Results for “$q”", "Recent")
            found.forEach { items += Item.Emoji(it) }
        } else {
            val r = recents()
            headerPos["Recent"] = items.size
            items += Item.Header(if (r.isEmpty()) "Recently used — emoji you use show up here" else "Recently used", "Recent")
            r.forEach { items += Item.Emoji(it) }
            EmojiData.categories.forEach { (_, name) ->
                headerPos[name] = items.size
                items += Item.Header(name, name)
                EmojiData.emoji[name].orEmpty().forEach { items += Item.Emoji(it) }
            }
        }

        val glm = GridLayoutManager(ctx, 8).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (items[position] is Item.Header) 8 else 1
            }
        }
        val list = RecyclerView(ctx).apply {
            layoutManager = glm
            adapter = EmojiAdapter(items)
            setPadding(dp(4f), 0, dp(4f), 0)
            clipToPadding = false
        }

        // Top row like Gboard: wide search bar, then category tabs (🕘 recent first)
        val tabs = Ui.row(ctx)
        val tabViews = LinkedHashMap<String, TextView>()
        fun highlight(cat: String) {
            tabViews.forEach { (name, v) -> v.background = Ui.rounded(if (name == cat) t.accent else 0, dp(18f).toFloat()) }
        }
        (listOf("🕘" to "Recent") + EmojiData.categories).forEach { (icon, name) ->
            val v = TextView(ctx).apply {
                text = icon
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                gravity = Gravity.CENTER
                setOnClickListener {
                    host.feedback()
                    if (searchQuery != null) { searchQuery = null; category = name; host.showPanel("emoji"); return@setOnClickListener }
                    headerPos[name]?.let { glm.scrollToPositionWithOffset(it, 0) }
                    category = name
                    highlight(name)
                }
            }
            tabViews[name] = v
            tabs.addView(v, LinearLayout.LayoutParams(dp(38f), dp(38f)).apply { marginEnd = dp(2f) })
        }
        val search = Ui.row(ctx).apply {
            setPadding(dp(14f), 0, dp(16f), 0)
            background = Ui.ripple(Ui.rounded(t.key, dp(22f).toFloat()), t)
            addView(com.omnikey.keyboard.ui.IconView(ctx, com.omnikey.keyboard.ui.Icons.SEARCH, t.text, 0, 20f),
                LinearLayout.LayoutParams(dp(24f), dp(24f)))
            addView(Ui.label(ctx, t, searchQuery ?: "Search emoji", 15f, if (searchQuery != null) t.text else t.hint).apply {
                setPadding(dp(12f), 0, 0, 0); maxLines = 1
            })
            setOnClickListener {
                host.startInternalInput("Search emoji (e.g. heart, party)") { query ->
                    searchQuery = query.ifBlank { null }
                    host.showPanel("emoji")
                }
            }
        }
        val top = Ui.row(ctx).apply { setPadding(dp(8f), dp(8f), dp(6f), dp(4f)) }
        top.addView(search, LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(6f) })
        top.addView(Ui.hScroll(ctx, tabs), LinearLayout.LayoutParams(dp(164f), dp(44f)))
        root.addView(top)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(mediaBar("emoji"))

        // Highlight the tab for the section you scroll through
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val first = glm.findFirstVisibleItemPosition()
                val cat = headerPos.entries.lastOrNull { it.value <= first }?.key ?: "Recent"
                if (cat != category) { category = cat; highlight(cat) }
            }
        })
        val startCat = if (category == "Recent" && recents().isEmpty()) "Smileys" else category
        if (searchQuery == null) headerPos[startCat]?.let { if (it > 0) glm.scrollToPositionWithOffset(it, 0) }
        highlight(if (searchQuery == null) startCat else "")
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

    private inner class EmojiAdapter(val items: List<Item>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position] is Item.Header) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val tv = TextView(parent.context).apply {
                if (viewType == 0) {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(t.hint)
                    setPadding(dp(10f), dp(14f), dp(10f), dp(6f))
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                } else {
                    // Big emoji like Gboard
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 31f)
                    gravity = Gravity.CENTER
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52f))
                    background = Ui.ripple(Ui.rounded(0, dp(10f).toFloat()), t)
                }
            }
            return object : RecyclerView.ViewHolder(tv) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val tv = holder.itemView as TextView
            when (val item = items[position]) {
                is Item.Header -> tv.text = item.title
                is Item.Emoji -> {
                    val base = item.e
                    val toned = SkinTones.supports(base)
                    val shown = if (toned) SkinTones.withSaved(host, base) else base
                    tv.text = shown
                    tv.foreground = if (toned) TonesMark(t.hint, dp(5f).toFloat()) else null
                    tv.setOnClickListener {
                        host.feedback()
                        host.commitFromPanel(shown)
                        addRecent(base)
                    }
                    tv.setOnLongClickListener { v -> if (toned) { showTones(v, base); true } else false }
                }
            }
        }
    }
}
