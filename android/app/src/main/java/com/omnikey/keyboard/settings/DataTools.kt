package com.omnikey.keyboard.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.omnikey.keyboard.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Backup, restore and reset of everything OmniKey stores. */
object DataTools {
    private const val VERSION = 1
    /** Small extra stores kept in their own SharedPreferences files. */
    private val sideStores = listOf("omnikey_lists", "clipboard", "emoji", "gifs")
    /** Learned data files in filesDir. */
    private fun learnedFiles(ctx: Context) = ctx.filesDir.listFiles()?.filter {
        it.isFile && (it.name.startsWith("user_words_") || it.name.startsWith("next_words_") || it.name.startsWith("style_samples"))
    }.orEmpty()

    /** Tells the running keyboard to reload its learned data and lists. */
    fun bumpData(ctx: Context) {
        Prefs(ctx).sp.edit().putLong(Prefs.K_DATA_VERSION, System.currentTimeMillis()).apply()
    }

    fun clearLearned(ctx: Context) {
        learnedFiles(ctx).forEach { it.delete() }
        bumpData(ctx)
    }

    fun resetAll(ctx: Context) {
        Prefs(ctx).sp.edit().clear().apply()
        sideStores.forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().apply() }
        learnedFiles(ctx).forEach { it.delete() }
        File(ctx.filesDir, "keyboard_background.jpg").delete()
        bumpData(ctx)
    }

    fun exportJson(ctx: Context): String {
        val root = JSONObject().put("omnikey_backup", VERSION)
        root.put("prefs", prefsToJson(Prefs(ctx).sp.all))
        val side = JSONObject()
        sideStores.forEach { side.put(it, prefsToJson(ctx.getSharedPreferences(it, Context.MODE_PRIVATE).all)) }
        root.put("stores", side)
        val files = JSONObject()
        learnedFiles(ctx).forEach { files.put(it.name, it.readText()) }
        root.put("files", files)
        return root.toString(2)
    }

    fun importJson(ctx: Context, text: String) {
        val root = JSONObject(text)
        require(root.has("omnikey_backup"))
        jsonToPrefs(root.getJSONObject("prefs"), Prefs(ctx).sp)
        root.optJSONObject("stores")?.let { side ->
            sideStores.forEach { name -> side.optJSONObject(name)?.let { jsonToPrefs(it, ctx.getSharedPreferences(name, Context.MODE_PRIVATE)) } }
        }
        root.optJSONObject("files")?.let { files ->
            learnedFiles(ctx).forEach { it.delete() }
            files.keys().forEach { name ->
                if (name.matches(Regex("(user_words|next_words)_[a-z]{2}\\.(txt|json)")) || name == "style_samples.txt") File(ctx.filesDir, name).writeText(files.getString(name))
            }
        }
        bumpData(ctx)
    }

    private fun prefsToJson(all: Map<String, *>): JSONObject {
        val o = JSONObject()
        all.forEach { (k, v) ->
            val entry = when (v) {
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                is String -> JSONObject().put("t", "s").put("v", v)
                is Set<*> -> JSONObject().put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                else -> null
            }
            if (entry != null) o.put(k, entry)
        }
        return o
    }

    private fun jsonToPrefs(o: JSONObject, sp: android.content.SharedPreferences) {
        val e = sp.edit().clear()
        o.keys().forEach { k ->
            val entry = o.getJSONObject(k)
            when (entry.getString("t")) {
                "b" -> e.putBoolean(k, entry.getBoolean("v"))
                "i" -> e.putInt(k, entry.getInt("v"))
                "l" -> e.putLong(k, entry.getLong("v"))
                "f" -> e.putFloat(k, entry.getDouble("v").toFloat())
                "s" -> e.putString(k, entry.getString("v"))
                "set" -> {
                    val arr = entry.getJSONArray("v")
                    e.putStringSet(k, (0 until arr.length()).map { arr.getString(it) }.toSet())
                }
            }
        }
        e.apply()
    }

    fun decodeScaled(ctx: Context, uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
        return if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
    }
}
