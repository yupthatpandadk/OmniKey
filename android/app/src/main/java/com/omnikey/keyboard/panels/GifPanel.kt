package com.omnikey.keyboard.panels

import android.content.Context
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.load
import com.omnikey.keyboard.OmniKeyService
import com.omnikey.keyboard.media.MediaCommitter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.net.URLEncoder

/** GIFs and stickers from GIPHY, your own stickers, and everything you've pinned. */
class GifPanel(host: OmniKeyService) : Panel(host) {

    data class Item(val preview: String?, val sendUrl: String?, val file: File?, val sticker: Boolean)

    var tab = "gifs"           // gifs | stickers | mine | pinned
    private var query: String? = null
    private var job: Job? = null
    private val sp get() = host.getSharedPreferences("gifs", Context.MODE_PRIVATE)

    private val loader by lazy {
        ImageLoader.Builder(host).components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
        }.crossfade(true).build()
    }

    override fun build(): View {
        val root = Ui.column(ctx)
        val tabs = Ui.row(ctx).apply { setPadding(dp(6f), dp(4f), dp(6f), dp(4f)) }
        val status = Ui.label(ctx, t, "", 14f, t.hint).apply { gravity = Gravity.CENTER; setPadding(dp(16f), dp(16f), dp(16f), 0) }
        val progress = ProgressBar(ctx).apply { visibility = View.GONE }
        val grid = RecyclerView(ctx).apply { layoutManager = GridLayoutManager(ctx, 3) }

        fun load() {
            job?.cancel()
            status.text = ""
            grid.adapter = Adapter(emptyList())
            when (tab) {
                "mine" -> {
                    val files = stickerDir().listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
                    grid.adapter = Adapter(files.map { Item(null, null, it, true) })
                    if (files.isEmpty()) status.text = "Add your own stickers in OmniKey settings → Stickers."
                }
                "pinned" -> {
                    val items = pinned()
                    grid.adapter = Adapter(items)
                    if (items.isEmpty()) status.text = "Long-press any GIF or sticker to pin it here."
                }
                else -> {
                    val key = host.prefs.giphyKey
                    if (key.isEmpty()) {
                        status.text = "Add a free GIPHY API key in OmniKey settings → GIFs to search GIFs and stickers."
                        return
                    }
                    progress.visibility = View.VISIBLE
                    job = host.scope.launch {
                        val result = runCatching { fetchGiphy(key, tab == "stickers", query) }
                        progress.visibility = View.GONE
                        result.onSuccess {
                            grid.adapter = Adapter(it)
                            if (it.isEmpty()) status.text = "Nothing found."
                        }.onFailure { status.text = "Couldn't load from GIPHY. Check your connection and API key." }
                    }
                }
            }
        }

        fun renderTabs() {
            tabs.removeAllViews()
            tabs.addView(Ui.chip(ctx, t, if (query != null) "🔍 $query" else "🔍 Search") {
                host.startInternalInput(if (tab == "stickers") "Search stickers" else "Search GIFs", query.orEmpty()) { q ->
                    query = q.ifBlank { null }
                    if (tab != "stickers") tab = "gifs"
                    host.showPanel("gif")
                }
            })
            listOf("gifs" to "GIFs", "stickers" to "Stickers", "mine" to "My stickers", "pinned" to "📌 Pinned").forEach { (id, label) ->
                tabs.addView(Ui.chip(ctx, t, label, selected = tab == id) {
                    host.feedback(); tab = id; renderTabs(); load()
                })
            }
        }

        root.addView(Ui.hScroll(ctx, tabs))
        if (query != null && (tab == "gifs" || tab == "stickers")) {
            root.addView(Ui.label(ctx, t, "Results for “$query”", 12f, t.hint).apply { setPadding(dp(10f), 0, 0, 0) })
        }
        val body = FrameLayout(ctx).apply {
            addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(progress, FrameLayout.LayoutParams(dp(36f), dp(36f), Gravity.CENTER))
        }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(mediaBar(if (tab == "gifs") "gif" else "stickers"))
        renderTabs()
        load()
        return root
    }

    override fun onHidden() { job?.cancel() }

    fun open(newTab: String) { tab = newTab; query = null }

    private fun stickerDir() = File(host.filesDir, "stickers").apply { mkdirs() }

    private suspend fun fetchGiphy(key: String, stickers: Boolean, q: String?): List<Item> = withContext(Dispatchers.IO) {
        val kind = if (stickers) "stickers" else "gifs"
        val rating = host.prefs.gifRating
        val lang = if (host.prefs.currentLanguage == "da") "da" else "en"
        val url = if (q.isNullOrBlank())
            "https://api.giphy.com/v1/$kind/trending?api_key=$key&limit=36&rating=$rating"
        else "https://api.giphy.com/v1/$kind/search?api_key=$key&limit=36&rating=$rating&lang=$lang&q=" + URLEncoder.encode(q, "UTF-8")
        val data = JSONObject(URL(url).readText()).getJSONArray("data")
        (0 until data.length()).mapNotNull { i ->
            val images = data.getJSONObject(i).optJSONObject("images") ?: return@mapNotNull null
            val preview = images.optJSONObject("fixed_width_downsampled")?.optString("url")
                ?: images.optJSONObject("fixed_width")?.optString("url")
            val send = images.optJSONObject("downsized")?.optString("url")
                ?: images.optJSONObject("original")?.optString("url")
            if (preview.isNullOrEmpty() || send.isNullOrEmpty()) null else Item(preview, send, null, stickers)
        }
    }

    // ---- pinning

    private fun pinned(): List<Item> = runCatching {
        val arr = JSONArray(sp.getString("pinned", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Item(o.optString("preview").ifEmpty { null }, o.optString("send").ifEmpty { null },
                o.optString("file").ifEmpty { null }?.let { f -> File(f) }, o.optBoolean("sticker"))
        }.filter { it.file == null || it.file.exists() }
    }.getOrDefault(emptyList())

    private fun samePin(a: Item, b: Item) = (a.sendUrl != null && a.sendUrl == b.sendUrl) || (a.file != null && a.file == b.file)

    private fun togglePin(item: Item) {
        val list = pinned().toMutableList()
        val existing = list.firstOrNull { samePin(it, item) }
        if (existing != null) { list.remove(existing); host.toast("Unpinned") } else { list.add(0, item); host.toast("📌 Pinned") }
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("preview", it.preview ?: "").put("send", it.sendUrl ?: "")
                .put("file", it.file?.absolutePath ?: "").put("sticker", it.sticker))
        }
        sp.edit().putString("pinned", arr.toString()).apply()
        if (tab == "pinned") host.showPanel("gif")
    }

    // ---- sending

    private fun send(item: Item) {
        host.feedback()
        host.scope.launch {
            try {
                val file = item.file ?: MediaCommitter.download(host, item.sendUrl!!, "gif")
                val mime = MediaCommitter.mimeFor(file)
                val ok = MediaCommitter.commit(host, host.currentInputConnection, host.currentInputEditorInfo, file, mime, item.sendUrl)
                if (!ok) {
                    if (item.sendUrl != null) {
                        host.commitFromPanel(item.sendUrl)
                        host.toast("This app doesn't take GIFs, so a link was added instead")
                    } else host.toast("This app doesn't accept stickers")
                }
            } catch (e: Exception) {
                host.toast("Couldn't send it. Check your connection.")
            }
        }
    }

    private inner class Adapter(val items: List<Item>) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val iv = ImageView(parent.context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(96f)).apply {
                    val m = dp(2f); setMargins(m, m, m, m)
                }
                background = Ui.rounded(t.key, dp(6f).toFloat())
                clipToOutline = true
            }
            return object : RecyclerView.ViewHolder(iv) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val item = items[position]
            val iv = holder.itemView as ImageView
            iv.scaleType = if (item.sticker) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
            if (item.file != null) iv.load(item.file, loader) else iv.load(item.preview, loader)
            iv.setOnClickListener { send(item) }
            iv.setOnLongClickListener { togglePin(item); true }
        }
    }
}
