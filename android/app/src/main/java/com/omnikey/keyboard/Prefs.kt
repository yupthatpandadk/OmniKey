package com.omnikey.keyboard

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

/** Typed access to every OmniKey setting. Keys match res/xml/preferences.xml. */
class Prefs(context: Context) {
    val sp: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)

    // Typing
    val languages: List<String>
        get() = (sp.getStringSet(K_LANGUAGES, null) ?: setOf("en", "da")).sorted().ifEmpty { listOf("en") }
    var currentLanguage: String
        get() = sp.getString(K_CURRENT_LANG, null)?.takeIf { it in languages } ?: languages.first()
        set(v) = sp.edit().putString(K_CURRENT_LANG, v).apply()
    val numberRow get() = sp.getBoolean(K_NUMBER_ROW, true)
    val autoCorrect get() = sp.getBoolean(K_AUTOCORRECT, true)
    val autoCapitalize get() = sp.getBoolean(K_AUTOCAP, true)
    val swipeTyping get() = sp.getBoolean(K_SWIPE, true)
    val doubleSpacePeriod get() = sp.getBoolean(K_DOUBLE_SPACE, true)
    val learnWords get() = sp.getBoolean(K_LEARN, true)
    val showKeyHints get() = sp.getBoolean(K_HINTS, true)

    // Feel
    val keySound get() = sp.getBoolean(K_SOUND, false)
    val vibrate get() = sp.getBoolean(K_VIBRATE, true)
    val vibrateMs get() = sp.getInt(K_VIBRATE_MS, 15)
    val keyHeightPercent get() = sp.getInt(K_KEY_HEIGHT, 100)
    var oneHanded: String
        get() = sp.getString(K_ONE_HANDED, "off") ?: "off"
        set(v) = sp.edit().putString(K_ONE_HANDED, v).apply()

    // Look
    val themeId get() = sp.getString(K_THEME, "midnight") ?: "midnight"
    val keyBorders get() = sp.getBoolean(K_KEY_BORDERS, true)
    val keyOpacity get() = sp.getInt(K_KEY_OPACITY, 70)
    val customKeyColor get() = color(K_CUSTOM_KEY, "#2A2F3A")
    val customTextColor get() = color(K_CUSTOM_TEXT, "#FFFFFF")
    val customAccent get() = color(K_CUSTOM_ACCENT, "#7C5CFF")

    private fun color(key: String, def: String): Int =
        runCatching { android.graphics.Color.parseColor(sp.getString(key, def)) }
            .getOrDefault(android.graphics.Color.parseColor(def))

    // Clipboard
    val clipboardHistory get() = sp.getBoolean(K_CLIP_HISTORY, true)
    val clipboardMax get() = sp.getString(K_CLIP_MAX, "50")?.toIntOrNull() ?: 50

    // AI
    val aiProvider get() = sp.getString(K_AI_PROVIDER, "ollama") ?: "ollama"
    val aiUrl get() = (sp.getString(K_AI_URL, "") ?: "").trim().trimEnd('/')
    val aiModel get() = (sp.getString(K_AI_MODEL, "llama3.1") ?: "llama3.1").trim()
    val aiKey get() = (sp.getString(K_AI_KEY, "") ?: "").trim()
    val translateTarget: String
        get() = sp.getString(K_TRANSLATE_TARGET, "English") ?: "English"

    // GIFs
    val giphyKey get() = (sp.getString(K_GIPHY_KEY, "") ?: "").trim()
    val gifRating get() = sp.getString(K_GIF_RATING, "pg-13") ?: "pg-13"

    fun setTranslateTarget(v: String) = sp.edit().putString(K_TRANSLATE_TARGET, v).apply()

    companion object {
        const val K_LANGUAGES = "languages"
        const val K_CURRENT_LANG = "current_language"
        const val K_NUMBER_ROW = "number_row"
        const val K_AUTOCORRECT = "autocorrect"
        const val K_AUTOCAP = "autocap"
        const val K_SWIPE = "swipe_typing"
        const val K_DOUBLE_SPACE = "double_space_period"
        const val K_LEARN = "learn_words"
        const val K_HINTS = "key_hints"
        const val K_SOUND = "key_sound"
        const val K_VIBRATE = "vibrate"
        const val K_VIBRATE_MS = "vibrate_ms"
        const val K_KEY_HEIGHT = "key_height"
        const val K_ONE_HANDED = "one_handed"
        const val K_THEME = "theme"
        const val K_KEY_BORDERS = "key_borders"
        const val K_KEY_OPACITY = "key_opacity"
        const val K_CUSTOM_KEY = "custom_key_color"
        const val K_CUSTOM_TEXT = "custom_text_color"
        const val K_CUSTOM_ACCENT = "custom_accent_color"
        const val K_CLIP_HISTORY = "clipboard_history"
        const val K_CLIP_MAX = "clipboard_max"
        const val K_AI_PROVIDER = "ai_provider"
        const val K_AI_URL = "ai_url"
        const val K_AI_MODEL = "ai_model"
        const val K_AI_KEY = "ai_key"
        const val K_TRANSLATE_TARGET = "translate_target"
        const val K_GIPHY_KEY = "giphy_key"
        const val K_GIF_RATING = "gif_rating"
        /** Bumped whenever the background image changes so the keyboard reloads it. */
        const val K_BG_VERSION = "bg_version"

        val LOOK_KEYS = setOf(
            K_THEME, K_KEY_BORDERS, K_KEY_OPACITY, K_CUSTOM_KEY, K_CUSTOM_TEXT,
            K_CUSTOM_ACCENT, K_BG_VERSION, K_KEY_HEIGHT, K_NUMBER_ROW, K_LANGUAGES,
            K_ONE_HANDED, K_HINTS
        )
    }
}
