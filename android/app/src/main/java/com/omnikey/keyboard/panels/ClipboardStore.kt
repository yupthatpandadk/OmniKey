package com.omnikey.keyboard.panels

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** [name] is an optional label you give a pinned item (shown instead of the start of the text). */
data class Clip(val id: Long, val text: String, val time: Long, val pinned: Boolean, val name: String? = null)

/** Clipboard history plus pinned items (pinned items never expire). */
class ClipboardStore(context: Context) {
    private val sp = context.getSharedPreferences("clipboard", Context.MODE_PRIVATE)
    private var cache: MutableList<Clip>? = null

    fun all(): List<Clip> = load().sortedWith(compareByDescending<Clip> { it.time })
    fun pinned(): List<Clip> = load().filter { it.pinned }.sortedByDescending { it.time }

    fun add(text: String, max: Int) {
        val t = text.trim().takeIf { it.isNotEmpty() } ?: return
        if (t.length > 20_000) return
        val list = load()
        val existing = list.firstOrNull { it.text == t }
        if (existing != null) {
            list.remove(existing)
            list.add(existing.copy(time = System.currentTimeMillis()))
        } else {
            list.add(Clip(System.nanoTime(), t, System.currentTimeMillis(), false))
        }
        // Trim oldest unpinned items
        val unpinned = list.filter { !it.pinned }.sortedByDescending { it.time }
        if (unpinned.size > max) list.removeAll(unpinned.drop(max).toSet())
        save()
    }

    fun addPinned(text: String, name: String? = null): Long? {
        val t = text.trim().takeIf { it.isNotEmpty() } ?: return null
        val list = load()
        list.removeAll { it.text == t }
        val id = System.nanoTime()
        list.add(Clip(id, t, System.currentTimeMillis(), true, name?.trim()?.ifEmpty { null }))
        save()
        return id
    }

    fun rename(id: Long, name: String) {
        val list = load()
        val i = list.indexOfFirst { it.id == id }
        if (i >= 0) list[i] = list[i].copy(name = name.trim().ifEmpty { null })
        save()
    }

    fun togglePin(id: Long) {
        val list = load()
        val i = list.indexOfFirst { it.id == id }
        if (i >= 0) list[i] = list[i].copy(pinned = !list[i].pinned)
        save()
    }

    fun delete(id: Long) { load().removeAll { it.id == id }; save() }
    fun clearUnpinned() { load().removeAll { !it.pinned }; save() }

    private fun load(): MutableList<Clip> {
        cache?.let { return it }
        val list = mutableListOf<Clip>()
        runCatching {
            val arr = JSONArray(sp.getString("items", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += Clip(o.getLong("id"), o.getString("text"), o.getLong("time"), o.optBoolean("pinned"),
                    o.optString("name", "").ifEmpty { null })
            }
        }
        cache = list
        return list
    }

    private fun save() {
        val arr = JSONArray()
        load().forEach {
            arr.put(JSONObject().put("id", it.id).put("text", it.text).put("time", it.time).put("pinned", it.pinned)
                .put("name", it.name ?: ""))
        }
        sp.edit().putString("items", arr.toString()).apply()
    }
}
