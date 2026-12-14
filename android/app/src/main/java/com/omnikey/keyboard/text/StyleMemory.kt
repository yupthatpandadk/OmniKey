package com.omnikey.keyboard.text

import android.content.Context
import java.io.File

/**
 * Sentences you finished typing (never from passwords or incognito apps).
 * Used to teach your AI how you write. Stays on the phone except when
 * OmniKey asks your own AI server to describe your style.
 */
class StyleMemory(context: Context) {
    private val file = File(context.filesDir, "style_samples.txt")
    private val max = 150

    @Synchronized
    fun samples(): List<String> = runCatching { if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList() }
        .getOrDefault(emptyList())

    /** Returns true if it was new. */
    @Synchronized
    fun add(sentence: String): Boolean {
        val s = sentence.replace(Regex("\\s+"), " ").trim()
        if (s.length < 12 || s.length > 400) return false
        if (Regex("[\\p{L}']+").findAll(s).count() < 4) return false
        val list = samples().toMutableList()
        if (list.any { it.equals(s, ignoreCase = true) }) return false
        list += s
        runCatching { file.writeText(list.takeLast(max).joinToString("\n")) }
        return true
    }

    fun recent(n: Int) = samples().takeLast(n)
    fun clear() { file.delete() }
}
