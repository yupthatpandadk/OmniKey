package com.omnikey.keyboard.text

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Next-word prediction: learns which word you tend to type after another
 * (word pairs), seeded with a few common pairs so it helps from day one.
 */
class NextWordModel(context: Context, private val language: String) {
    private val file = File(context.filesDir, "next_words_$language.json")
    private val pairs = HashMap<String, HashMap<String, Int>>()
    @Volatile private var loaded = false
    private var dirty = false

    @Synchronized
    fun load() {
        if (loaded) return
        seed(if (language == "da") SEED_DA else SEED_EN)
        runCatching {
            if (file.exists()) {
                val root = JSONObject(file.readText())
                root.keys().forEach { prev ->
                    val o = root.getJSONObject(prev)
                    val m = pairs.getOrPut(prev) { HashMap() }
                    o.keys().forEach { next -> m[next] = (m[next] ?: 0) + o.getInt(next) }
                }
            }
        }
        loaded = true
    }

    private fun seed(data: String) {
        data.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val prev = line.substringBefore(':').trim()
            val nexts = line.substringAfter(':').trim().split(' ').filter { it.isNotEmpty() }
            val m = pairs.getOrPut(prev) { HashMap() }
            nexts.forEachIndexed { i, n -> m[n] = maxOf(m[n] ?: 0, (nexts.size - i)) }
        }
    }

    @Synchronized
    fun learn(prev: String, next: String) {
        val p = prev.lowercase(); val n = next.lowercase()
        if (p.isEmpty() || n.isEmpty() || p.length > 30 || n.length > 30) return
        val m = pairs.getOrPut(p) { HashMap() }
        // Your own pairs count more than the built-in seeds.
        m[n] = (m[n] ?: 0) + 3
        if (m.size > 60) m.entries.minByOrNull { it.value }?.let { m.remove(it.key) }
        dirty = true
    }

    /** Learns "a b → next" so predictions use the two words before the cursor. */
    @Synchronized
    fun learn3(a: String, b: String, next: String) = learn("${a.lowercase()} ${b.lowercase()}", next)

    @Synchronized
    fun predict(prev: String?, max: Int = 3, prev2: String? = null): List<String> {
        if (!loaded) return emptyList()
        val out = LinkedHashSet<String>()
        if (prev2 != null && prev != null) {
            pairs["${prev2.lowercase()} ${prev.lowercase()}"]?.entries?.sortedByDescending { it.value }?.forEach { out += it.key }
        }
        val key = prev?.lowercase() ?: START
        pairs[key]?.entries?.sortedByDescending { it.value }?.forEach { out += it.key }
        return out.take(max)
    }

    @Synchronized
    fun save() {
        if (!dirty) return
        runCatching {
            val root = JSONObject()
            pairs.forEach { (p, m) ->
                val o = JSONObject()
                m.forEach { (n, c) -> if (c >= 3) o.put(n, c) } // only learned pairs are stored
                if (o.length() > 0) root.put(p, o)
            }
            file.writeText(root.toString())
            dirty = false
        }
    }

    fun clear() { synchronized(this) { pairs.clear(); file.delete(); loaded = false } }

    companion object {
        /** Used for the first word of a sentence. */
        const val START = "<s>"

        private val SEED_EN = """
            <s>: i the thanks hi ok
            i: am think will have just love don't can
            i'm: not going so sure on
            you: are can have know want
            thank: you
            thanks: for so a
            how: are is was about
            what: do is are time
            see: you
            on: my the my way
            at: the home work
            in: the a
            going: to
            want: to
            have: a to you
            will: be
            can: you i we
            let: me
            let's: go do
            good: morning night luck
            love: you
            are: you we
            be: there back
        """.trimIndent()

        private val SEED_DA = """
            <s>: jeg hej tak det vi
            jeg: er har kommer tror skal kan
            hej: med
            tak: for skal
            hvad: laver er så
            hvordan: går har
            det: er var går
            er: du det på
            har: du det
            kan: du vi
            vi: ses er skal kan
            ses: i
            i: morgen dag aften
            godt: nytår
            god: morgen nat weekend
            på: vej
            skal: vi du
            kommer: du hjem
        """.trimIndent()
    }
}
