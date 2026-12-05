package com.omnikey.keyboard.panels

import android.content.Context

/** Emoji per category plus search words, loaded once from assets/emoji.tsv (made by tools/gen_emoji.py). */
object EmojiData {
    /** icon to category name, in display order */
    var categories: List<Pair<String, String>> = emptyList(); private set
    var emoji: Map<String, List<String>> = emptyMap(); private set
    /** emoji -> searchable words */
    var keywords: Map<String, String> = emptyMap(); private set

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (categories.isNotEmpty()) return
        val cats = LinkedHashMap<String, String>()
        val byCat = LinkedHashMap<String, MutableList<String>>()
        val kw = LinkedHashMap<String, String>()
        context.assets.open("emoji.tsv").bufferedReader().useLines { lines ->
            lines.forEach { line ->
                if (line.startsWith("#") || line.isBlank()) return@forEach
                val p = line.split('\t')
                if (p.size < 3) return@forEach
                cats.putIfAbsent(p[0], p[1])
                byCat.getOrPut(p[0]) { mutableListOf() } += p[2]
                if (p.size > 3) kw.putIfAbsent(p[2], p[3])
            }
        }
        categories = cats.map { (name, icon) -> icon to name }
        emoji = byCat
        keywords = kw
    }
}
