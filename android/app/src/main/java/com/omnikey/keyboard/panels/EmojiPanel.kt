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
        val title = Ui.label(ctx, t, "", 12f, t.hint).apply { setPadding(dp(10f), dp(4f), 0, 0) }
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
                tabs.addView(TextView(ctx).apply {
                    text = icon
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                    gravity = Gravity.CENTER
                    val selected = searchQuery == null && name == category
                    background = Ui.rounded(if (selected) t.keyPressed else 0, dp(8f).toFloat())
                    setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
                    setOnClickListener { host.feedback(); searchQuery = null; category = name; refresh() }
                })
            }
        }

        val topRow = Ui.row(ctx).apply {
            addView(Ui.hScroll(ctx, tabs), LinearLayout.LayoutParams(0, dp(40f), 1f))
        }
        root.addView(topRow)
        root.addView(title)
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(bottomBar("🔍 Search" to {
            host.startInternalInput("Search emoji (e.g. heart, party)") { q ->
                searchQuery = q.ifBlank { null }
                // startInternalInput reopens this panel before calling us, so rebuild
                host.showPanel("emoji")
            }
        }, "␣" to { host.commitFromPanel(" ") }))
        if (recents().isNotEmpty() && searchQuery == null && category == "Smileys") category = "Recent"
        refresh()
        return root
    }

    override fun onHidden() { /* keep category; clear search next time */ }

    private inner class EmojiAdapter(val items: List<String>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val tv = TextView(parent.context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                gravity = Gravity.CENTER
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46f))
                background = Ui.ripple(Ui.rounded(0, dp(8f).toFloat()), t)
            }
            return object : RecyclerView.ViewHolder(tv) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val e = items[position]
            (holder.itemView as TextView).apply {
                text = e
                setOnClickListener {
                    host.feedback()
                    host.commitFromPanel(e)
                    addRecent(e)
                    searchQuery = null
                }
            }
        }
    }
}
