package com.omnikey.keyboard.text

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A simple named list of (key, value) pairs saved as JSON. */
open class PairStore(context: Context, private val name: String) {
    private val sp = context.getSharedPreferences("omnikey_lists", Context.MODE_PRIVATE)

    fun all(): List<Pair<String, String>> = runCatching {
        val arr = JSONArray(sp.getString(name, "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.getString("k") to o.getString("v") } }
    }.getOrDefault(emptyList())

    fun put(key: String, value: String) {
        val k = key.trim(); val v = value.trim()
        if (k.isEmpty() || v.isEmpty()) return
        save(all().filter { !it.first.equals(k, ignoreCase = true) } + (k to v))
    }

    fun remove(key: String) = save(all().filter { it.first != key })

    fun replaceAll(list: List<Pair<String, String>>) = save(list)

    private fun save(list: List<Pair<String, String>>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("k", it.first).put("v", it.second)) }
        sp.edit().putString(name, arr.toString()).apply()
    }

    fun rawJson(): String = sp.getString(name, "[]") ?: "[]"
    fun setRawJson(json: String) = sp.edit().putString(name, json).apply()
}

/** Text shortcuts: type "brb" → "be right back". */
class ShortcutStore(context: Context) : PairStore(context, "shortcuts") {
    fun expansionFor(word: String): String? =
        all().firstOrNull { it.first.equals(word, ignoreCase = true) }?.second
}

/** Your own AI instructions, shown as buttons in the ✨ panel. */
class PromptStore(context: Context) : PairStore(context, "ai_prompts")

/** Finds an emoji for the word you are typing ("pizza" → 🍕). */
object EmojiSuggest {
    private var index: Map<String, String>? = null

    fun forWord(context: Context, word: String): String? {
        if (word.length < 3) return null
        val idx = index ?: build(context).also { index = it }
        return idx[word.lowercase()]
    }

    private fun build(context: Context): Map<String, String> {
        com.omnikey.keyboard.panels.EmojiData.ensureLoaded(context)
        val out = HashMap<String, String>()
        val skip = setOf("face", "with", "and", "of", "the", "sign", "symbol", "mark", "button", "small", "large",
            "black", "white", "medium", "light", "dark", "skin", "tone", "letter", "squared", "flag", "type")
        com.omnikey.keyboard.panels.EmojiData.keywords.forEach { (emoji, words) ->
            words.split(' ').filter { it.length >= 3 && it !in skip }.forEach { w ->
                out.putIfAbsent(w, emoji)
                // simple plural: "cats" → 🐈
                out.putIfAbsent(w + "s", emoji)
            }
        }
        // A few everyday words that names alone miss
        mapOf(
            "love" to "❤️", "lol" to "😂", "haha" to "😂", "happy" to "😊", "sad" to "😢", "ok" to "👌",
            "yes" to "👍", "no" to "👎", "party" to "🎉", "birthday" to "🎂", "coffee" to "☕", "beer" to "🍺",
            "car" to "🚗", "home" to "🏠", "sleep" to "😴", "tired" to "😴", "hot" to "🔥", "cold" to "🥶",
            "kærlighed" to "❤️", "elsker" to "❤️", "tillykke" to "🎉", "fødselsdag" to "🎂", "kaffe" to "☕",
            "øl" to "🍺", "bil" to "🚗", "hjem" to "🏠", "sov" to "😴", "træt" to "😴", "glad" to "😊",
            "ked" to "😢", "jul" to "🎄", "kram" to "🤗", "tak" to "🙏", "thanks" to "🙏", "pizza" to "🍕",
        ).forEach { (w, e) -> out[w] = e }
        return out
    }
}
