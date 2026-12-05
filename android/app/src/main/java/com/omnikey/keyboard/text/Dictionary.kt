package com.omnikey.keyboard.text

import android.content.Context
import java.io.File
import kotlin.math.abs
import kotlin.math.min

/**
 * Word list for one language: completions, typo corrections (keyboard-aware),
 * swipe decoding and learning of the user's own words.
 */
class Dictionary(private val context: Context, val language: String) {

    private val freq = HashMap<String, Int>(120_000)
    private var sorted: Array<String> = emptyArray()
    private val userCounts = HashMap<String, Int>()
    private val userFile = File(context.filesDir, "user_words_$language.txt")
    @Volatile var loaded = false; private set

    /** Blocking; call off the main thread. */
    fun load() {
        if (loaded) return
        runCatching {
            context.assets.open("words_$language.txt").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val tab = line.indexOf('\t')
                    if (tab > 0) freq[line.substring(0, tab)] = line.substring(tab + 1).trim().toIntOrNull() ?: 1
                }
            }
        }
        if (userFile.exists()) {
            userFile.readLines().forEach { line ->
                val parts = line.split('\t')
                if (parts.size == 2) {
                    val c = parts[1].toIntOrNull() ?: 1
                    userCounts[parts[0]] = c
                    if (c >= LEARN_THRESHOLD) freq[parts[0]] = maxOf(freq[parts[0]] ?: 0, 140 + min(c, 100))
                }
            }
        }
        sorted = freq.keys.toTypedArray().also { it.sort() }
        loaded = true
    }

    fun contains(word: String): Boolean {
        val w = word.lowercase()
        return freq.containsKey(w) || freq.containsKey(word)
    }

    fun frequency(word: String) = freq[word.lowercase()] ?: 0

    @Synchronized
    fun learn(word: String) {
        val w = word.lowercase()
        if (w.length < 2 || w.length > 30 || w.any { it.isDigit() }) return
        val c = (userCounts[w] ?: 0) + 1
        userCounts[w] = c
        if (c >= LEARN_THRESHOLD) {
            val isNew = !freq.containsKey(w)
            freq[w] = maxOf(freq[w] ?: 0, 140 + min(c, 100))
            if (isNew) sorted = (sorted + w).also { it.sort() }
        }
    }

    @Synchronized
    fun forget(word: String) {
        val w = word.lowercase()
        userCounts.remove(w)
        save()
    }

    @Synchronized
    fun save() {
        runCatching {
            userFile.writeText(userCounts.entries.joinToString("\n") { "${it.key}\t${it.value}" })
        }
    }

    fun clearLearned() {
        userCounts.clear(); userFile.delete()
    }

    // --------------------------------------------------------------- suggestions

    data class Suggestion(val word: String, val score: Double, val isCorrection: Boolean)

    fun suggest(typed: String, max: Int = 3): List<Suggestion> {
        if (!loaded || typed.isEmpty()) return emptyList()
        val w = typed.lowercase()
        val out = LinkedHashMap<String, Suggestion>()

        // 1) Completions: words that start with what was typed.
        val start = lowerBound(w)
        var i = start
        val completions = ArrayList<Suggestion>()
        var scanned = 0
        while (i < sorted.size && sorted[i].startsWith(w) && scanned < 8000) {
            val cand = sorted[i]
            if (cand != w) {
                val f = freq[cand] ?: 0
                completions += Suggestion(cand, f / 255.0 - (cand.length - w.length) * 0.015, false)
            }
            i++; scanned++
        }
        completions.sortByDescending { it.score }

        // 2) Corrections: close words by keyboard-aware edit distance.
        val corrections = corrections(w, 4)

        corrections.firstOrNull()?.let { out[it.word] = it }
        completions.take(max).forEach { out.putIfAbsent(it.word, it) }
        corrections.drop(1).forEach { out.putIfAbsent(it.word, it) }
        return out.values.take(max).map { it.copy(word = matchCase(typed, it.word)) }
    }

    /** Best automatic fix for a word the user just finished, or null to leave it alone. */
    fun autoCorrect(typed: String, level: String = "normal"): String? {
        if (!loaded || typed.length < 2) return null
        if (typed.any { !it.isLetter() && it != '\'' }) return null
        val w = typed.lowercase()
        if (freq.containsKey(w)) return null
        if ((userCounts[w] ?: 0) >= 1) return null // the user has typed it before; trust them
        val best = corrections(w, 1, if (level == "aggressive") 2.0 else null).firstOrNull() ?: return null
        val (short, long, rare) = when (level) {
            "mild" -> Triple(0.5, 1.0, -0.3)
            "aggressive" -> Triple(1.5, 2.0, -1.2)
            else -> Triple(1.0, 1.5, -0.6)
        }
        val allowed = if (w.length >= 6) long else short
        if (best.score < rare) return null // too rare a word for such a big change
        val cost = (freq[best.word] ?: 0) / 255.0 - best.score
        if (cost > allowed) return null
        return matchCase(typed, best.word)
    }

    private fun corrections(w: String, max: Int, costOverride: Double? = null): List<Suggestion> {
        if (w.length < 2) return emptyList()
        val firstOptions = (Proximity.neighbours(language, w[0]) + w[0]).toSet()
        val maxCost = costOverride ?: if (w.length <= 3) 1.0 else if (w.length <= 6) 1.5 else 2.0
        val results = ArrayList<Suggestion>()
        for (first in firstOptions) {
            val key = first.toString()
            var i = lowerBound(key)
            while (i < sorted.size && sorted[i].startsWith(key)) {
                val cand = sorted[i]; i++
                if (abs(cand.length - w.length) > 2 || cand == w) continue
                val d = distance(w, cand, maxCost)
                if (d <= maxCost) {
                    val f = freq[cand] ?: 0
                    results += Suggestion(cand, f / 255.0 - d, true)
                }
            }
        }
        results.sortByDescending { it.score }
        return results.take(max)
    }

    /** Damerau–Levenshtein where hitting a neighbouring key only costs half. */
    private fun distance(a: String, b: String, limit: Double): Double {
        val n = a.length; val m = b.length
        val d = Array(n + 1) { DoubleArray(m + 1) }
        for (x in 0..n) d[x][0] = x.toDouble()
        for (y in 0..m) d[0][y] = y.toDouble()
        for (x in 1..n) {
            var rowMin = Double.MAX_VALUE
            for (y in 1..m) {
                val ca = a[x - 1]; val cb = b[y - 1]
                val sub = when {
                    ca == cb -> 0.0
                    Proximity.base(ca) == Proximity.base(cb) -> 0.25 // e vs é
                    Proximity.isNeighbour(language, ca, cb) -> 0.5
                    else -> 1.0
                }
                var v = minOf(d[x - 1][y] + 1, d[x][y - 1] + 1, d[x - 1][y - 1] + sub)
                if (x > 1 && y > 1 && ca == b[y - 2] && a[x - 2] == cb) v = minOf(v, d[x - 2][y - 2] + 0.6)
                d[x][y] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > limit) return rowMin
        }
        return d[n][m]
    }

    // --------------------------------------------------------------- swipe

    /** Turns the letters a finger passed over into likely words. */
    fun decodeSwipe(path: String, max: Int = 5): List<String> {
        if (!loaded || path.length < 2) return emptyList()
        val p = path.lowercase()
        val first = p.first()
        val lastChars = setOf(p.last(), p[p.length - 2]) + Proximity.neighbours(language, p.last())
        val results = ArrayList<Pair<String, Double>>()
        val key = first.toString()
        var i = lowerBound(key)
        while (i < sorted.size && sorted[i].startsWith(key)) {
            val cand = sorted[i]; i++
            if (cand.length < 2 || cand.length > p.length + 3) continue
            if (cand.last() !in lastChars) continue
            if (!isSubsequence(cand, p)) continue
            val f = (freq[cand] ?: 0) / 255.0
            val coverage = cand.length.toDouble() / p.length
            val lastBonus = if (cand.last() == p.last()) 0.3 else 0.0
            results += cand to (f * 1.4 + coverage * 1.2 + lastBonus)
        }
        return results.sortedByDescending { it.second }.take(max).map { it.first }
    }

    private fun isSubsequence(word: String, path: String): Boolean {
        var j = 0
        for (c in word) {
            // doubled letters ("hello") can reuse the same path letter
            if (j > 0 && path[j - 1] == c) continue
            while (j < path.length && path[j] != c && Proximity.base(path[j]) != c) j++
            if (j == path.length) return false
            j++
        }
        return true
    }

    // --------------------------------------------------------------- helpers

    private fun lowerBound(prefix: String): Int {
        var lo = 0; var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < prefix) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        const val LEARN_THRESHOLD = 2

        fun matchCase(typed: String, word: String): String = when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
            typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercase() }
            else -> word
        }
    }
}

/** Which keys sit next to each other, so typos on neighbouring keys are cheap. */
object Proximity {
    private val rowsEn = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val rowsDa = listOf("qwertyuiopå", "asdfghjklæø", "zxcvbnm")
    private val cache = HashMap<String, Map<Char, Set<Char>>>()

    private fun build(rows: List<String>): Map<Char, Set<Char>> {
        val pos = HashMap<Char, Pair<Float, Int>>()
        rows.forEachIndexed { r, row -> row.forEachIndexed { c, ch -> pos[ch] = (c + r * 0.5f) to r } }
        return pos.mapValues { (ch, p) ->
            pos.filter { (o, q) -> o != ch && abs(q.second - p.second) <= 1 && abs(q.first - p.first) <= 1.01f }.keys
        }
    }

    private fun map(lang: String) = cache.getOrPut(lang) { build(if (lang == "da") rowsDa else rowsEn) }
    fun neighbours(lang: String, c: Char): Set<Char> = map(lang)[c] ?: emptySet()
    fun isNeighbour(lang: String, a: Char, b: Char) = neighbours(lang, a).contains(b)

    private const val ACCENTED = "àáâäãāéèêëēíìîïīóòôöõōúùûüūçñýÿ"
    private const val PLAIN = "aaaaaaeeeeeiiiiioooooouuuuucnyy"
    fun base(c: Char): Char { val i = ACCENTED.indexOf(c); return if (i >= 0) PLAIN[i] else c }
}
