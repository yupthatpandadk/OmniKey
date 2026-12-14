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
                    if (freq.containsKey(parts[0])) freq[parts[0]] = maxOf(freq[parts[0]] ?: 0, personal(c))
                    else if (c >= LEARN_THRESHOLD) freq[parts[0]] = 140 + min(c, 100)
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
        if (freq.containsKey(w)) {
            // Words you use climb the ranking, so suggestions and swipes favour your words
            freq[w] = maxOf(freq[w] ?: 0, personal(c))
        } else if (c >= LEARN_THRESHOLD) {
            freq[w] = maxOf(freq[w] ?: 0, 140 + min(c, 100))
            sorted = (sorted + w).also { it.sort() }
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
        return out.values.take(max).map { it.copy(word = fixI(matchCase(typed, it.word))) }
    }

    /** Best automatic fix for a word the user just finished, or null to leave it alone. */
    fun autoCorrect(typed: String, level: String = "normal"): String? {
        if (!loaded || typed.length < 2) return null
        if (typed.any { !it.isLetter() && it != '\'' }) return null
        val w = typed.lowercase()
        if (language == "en" && (w == "i" || w.startsWith("i'")) && typed[0] == 'i') return fixI(w) // "i" → "I", "im" handled below
        if ((userCounts[w] ?: 0) >= 1) return null // the user has typed it before; trust them
        val known = freq[w] ?: 0
        if (known >= COMMON) return null           // a normal word: leave it alone
        val (short, long, rare) = when (level) {
            "mild" -> Triple(0.5, 1.0, -0.3)
            "aggressive" -> Triple(1.5, 2.0, -1.2)
            else -> Triple(1.0, 1.5, -0.6)
        }
        val best = corrections(w, 3, if (level == "aggressive") 2.0 else null)
            .maxByOrNull { (freq[it.word] ?: 0) / 255.0 - costOf(it) * 1.2 }
        if (best != null) {
            val fBest = freq[best.word] ?: 0
            val cost = costOf(best)
            if (known > 0) {
                // A rare spelling that is really a typo of a common word ("teh", "thier", "cant")
                val maxCost = if (level == "aggressive") 1.0 else 0.6
                if (cost <= maxCost && fBest >= known + 80) return fixI(matchCase(typed, best.word))
            } else {
                val allowed = if (w.length >= 6) long else short
                if (best.score >= rare && cost <= allowed) return fixI(matchCase(typed, best.word))
            }
        }
        // Unknown and clearly the start of one common word ("becau" → "because")
        if (known < 70 && w.length >= 4 && level != "mild") {
            val comps = completionsOf(w, 2)
            val top = comps.firstOrNull()
            if (top != null && (freq[top] ?: 0) >= 170 && top.length - w.length <= 4 &&
                (comps.getOrNull(1)?.let { (freq[top] ?: 0) - (freq[it] ?: 0) >= 40 } != false)
            ) return fixI(matchCase(typed, top))
        }
        return null
    }

    /** How common a word is for you after using it [c] times (0–255). */
    private fun personal(c: Int) = min(250, 110 + 12 * c)

    /** Number of words you have taught OmniKey. */
    val learnedCount get() = userCounts.size

    /** English "I" is always a capital: i → I, i'm → I'm. */
    private fun fixI(word: String): String =
        if (language == "en" && (word == "i" || word.startsWith("i'"))) "I" + word.substring(1) else word

    private fun costOf(s: Suggestion) = (freq[s.word] ?: 0) / 255.0 - s.score

    private fun completionsOf(w: String, max: Int): List<String> {
        val out = ArrayList<String>()
        var i = lowerBound(w)
        while (i < sorted.size && sorted[i].startsWith(w)) { if (sorted[i] != w) out += sorted[i]; i++ }
        return out.sortedByDescending { freq[it] ?: 0 }.take(max)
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
                // A missing/extra apostrophe is cheap ("cant" → "can't")
                val del = if (ca == '\'') 0.3 else 1.0
                val ins = if (cb == '\'') 0.3 else 1.0
                var v = minOf(d[x - 1][y] + del, d[x][y - 1] + ins, d[x - 1][y - 1] + sub)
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

    /**
     * Gboard-style gesture decoding: compares the shape and position of your finger's
     * path with the ideal path through each candidate word's keys. Frequency only breaks ties.
     * [centers] maps each letter to its key centre; [keyW] is one key's width in pixels.
     */
    fun decodeGesture(
        points: List<android.graphics.PointF>, centers: Map<Char, android.graphics.PointF>, keyW: Float,
        max: Int = 5, context: Map<String, Double> = emptyMap(),
    ): List<String> {
        if (!loaded || points.size < 2 || centers.isEmpty()) return emptyList()
        val user = resample(points.map { it.x to it.y }, N)
        val userBox = box(user)
        val start = points.first(); val end = points.last()
        fun near(p: android.graphics.PointF, radius: Float) =
            centers.filter { (_, c) -> kotlin.math.hypot(c.x - p.x, c.y - p.y) <= radius }.keys
        val starts = near(start, keyW * 1.1f).ifEmpty { setOf(centers.minByOrNull { (_, c) -> kotlin.math.hypot(c.x - start.x, c.y - start.y) }!!.key) }
        val ends = near(end, keyW * 1.25f)
        // Total length of the finger path, in keys
        var pathLen = 0f
        for (i in 1 until points.size) pathLen += kotlin.math.hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        val results = ArrayList<Pair<String, Double>>()
        for (first in starts) {
            val key = first.toString()
            var i = lowerBound(key)
            while (i < sorted.size && sorted[i].startsWith(key)) {
                val w = sorted[i]; i++
                if (w.length < 2 || w.length > 24) continue
                if (ends.isNotEmpty() && w.last() !in ends) continue
                val ideal = w.mapNotNull { ch -> (centers[ch] ?: centers[Proximity.base(ch)])?.let { it.x to it.y } }
                if (ideal.size != w.length) continue
                // Quick reject: ideal path length must be roughly the finger path length
                var idealLen = 0f
                for (k in 1 until ideal.size) idealLen += kotlin.math.hypot(ideal[k].first - ideal[k - 1].first, ideal[k].second - ideal[k - 1].second)
                if (idealLen > pathLen * 1.8f + keyW || idealLen < pathLen * 0.45f - keyW) continue
                // Every letter must be passed close by, in order
                if (!passesNear(ideal, points, keyW * 1.5f)) continue
                val idealPts = resample(ideal, N)
                // 1) Location: how far your finger was from the ideal path, start and end count double
                var loc = 0.0; var wsum = 0.0
                for (k in user.indices) {
                    val wgt = if (k < 4 || k >= N - 4) 2.0 else 1.0
                    loc += wgt * kotlin.math.hypot((user[k].first - idealPts[k].first).toDouble(), (user[k].second - idealPts[k].second).toDouble())
                    wsum += wgt
                }
                loc /= wsum * keyW
                // 2) Shape: same comparison after moving/scaling the ideal path onto your swipe
                val ib = box(idealPts)
                val sx = if (ib[2] > 1f) userBox[2] / ib[2] else 1f
                val sy = if (ib[3] > 1f) userBox[3] / ib[3] else 1f
                var shape = 0.0
                for (k in user.indices) {
                    val ix = userBox[0] + (idealPts[k].first - ib[0]) * sx
                    val iy = userBox[1] + (idealPts[k].second - ib[1]) * sy
                    shape += kotlin.math.hypot((user[k].first - ix).toDouble(), (user[k].second - iy).toDouble())
                }
                shape /= N * keyW
                val dist = 0.55 * loc + 0.45 * shape
                val f = (freq[w] ?: 1).coerceAtLeast(1)
                val score = -dist * 3.5 + kotlin.math.ln(f / 255.0) * 0.4 + (context[w] ?: 0.0)
                results += w to score
            }
        }
        return results.sortedByDescending { it.second }.take(max).map { it.first }
    }

    /** min x, min y, width, height */
    private fun box(pts: List<Pair<Float, Float>>): FloatArray {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        pts.forEach { (x, y) -> if (x < minX) minX = x; if (y < minY) minY = y; if (x > maxX) maxX = x; if (y > maxY) maxY = y }
        return floatArrayOf(minX, minY, maxX - minX, maxY - minY)
    }

    private fun passesNear(ideal: List<Pair<Float, Float>>, pts: List<android.graphics.PointF>, radius: Float): Boolean {
        var j = 0
        for (c in ideal) {
            var found = false
            while (j < pts.size) {
                if (kotlin.math.hypot(pts[j].x - c.first, pts[j].y - c.second) <= radius) { found = true; break }
                j++
            }
            if (!found) return false
        }
        return true
    }

    /** Spreads [n] points evenly along a polyline. */
    private fun resample(src: List<Pair<Float, Float>>, n: Int): List<Pair<Float, Float>> {
        if (src.size == 1) return List(n) { src[0] }
        var total = 0f
        for (i in 1 until src.size) total += kotlin.math.hypot(src[i].first - src[i - 1].first, src[i].second - src[i - 1].second)
        if (total == 0f) return List(n) { src[0] }
        val step = total / (n - 1)
        val out = ArrayList<Pair<Float, Float>>(n)
        out += src[0]
        var acc = 0f
        var prev = src[0]
        var i = 1
        while (i < src.size && out.size < n) {
            val cur = src[i]
            val seg = kotlin.math.hypot(cur.first - prev.first, cur.second - prev.second)
            if (acc + seg >= step && seg > 0f) {
                val t = (step - acc) / seg
                val q = (prev.first + t * (cur.first - prev.first)) to (prev.second + t * (cur.second - prev.second))
                out += q
                prev = q
                acc = 0f
            } else {
                acc += seg
                prev = cur
                i++
            }
        }
        while (out.size < n) out += src.last()
        return out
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
        /** Words at least this common (0–255) are never autocorrected. */
        private const val COMMON = 120
        private const val N = 48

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
