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
    val numberRow get() = sp.getBoolean(K_NUMBER_ROW, false)
    val autoCorrect get() = sp.getBoolean(K_AUTOCORRECT, true)
    val autoCapitalize get() = sp.getBoolean(K_AUTOCAP, true)
    val swipeTyping get() = sp.getBoolean(K_SWIPE, true)
    val doubleSpacePeriod get() = sp.getBoolean(K_DOUBLE_SPACE, true)
    val learnWords get() = sp.getBoolean(K_LEARN, true)
    val showKeyHints get() = sp.getBoolean(K_HINTS, true)
    /** mild | normal | aggressive */
    val autoCorrectLevel get() = sp.getString(K_AUTOCORRECT_LEVEL, "normal") ?: "normal"
    val nextWord get() = sp.getBoolean(K_NEXT_WORD, true)
    val emojiSuggestions get() = sp.getBoolean(K_EMOJI_SUGGEST, true)
    val shortcutsOn get() = sp.getBoolean(K_SHORTCUTS, true)
    val autoSpacePunctuation get() = sp.getBoolean(K_AUTO_SPACE_PUNCT, true)

    // Keys (advanced)
    val keyGapDp get() = sp.getInt(K_KEY_GAP, 3)
    val keyRadiusDp get() = sp.getInt(K_KEY_RADIUS, 7)
    val longPressMs get() = sp.getInt(K_LONG_PRESS, 330)
    val font get() = sp.getString(K_FONT, "default") ?: "default"
    val labelSizePercent get() = sp.getInt(K_LABEL_SIZE, 100)
    val keyPreview get() = sp.getBoolean(K_KEY_PREVIEW, true)
    val swipeTrail get() = sp.getBoolean(K_SWIPE_TRAIL, true)
    val cursorSpeed get() = sp.getInt(K_CURSOR_SPEED, 11)

    // Privacy
    val incognitoApps: Set<String> get() = sp.getStringSet(K_INCOGNITO_APPS, emptySet()) ?: emptySet()

    // Feel
    val keySound get() = sp.getBoolean(K_SOUND, false)
    val vibrate get() = sp.getBoolean(K_VIBRATE, true)
    val vibrateMs get() = sp.getInt(K_VIBRATE_MS, 15)
    val keyHeightPercent get() = sp.getInt(K_KEY_HEIGHT, 100)
    var floating: Boolean
        get() = sp.getBoolean(K_FLOATING, false)
        set(v) = sp.edit().putBoolean(K_FLOATING, v).apply()
    var floatX: Float
        get() = sp.getFloat("float_x", -1f)
        set(v) = sp.edit().putFloat("float_x", v).apply()
    var floatY: Float
        get() = sp.getFloat("float_y", -1f)
        set(v) = sp.edit().putFloat("float_y", v).apply()
    var oneHanded: String
        get() = sp.getString(K_ONE_HANDED, "off") ?: "off"
        set(v) = sp.edit().putString(K_ONE_HANDED, v).apply()

    // Look
    val themeId get() = sp.getString(K_THEME, "gboard") ?: "gboard"
    val languageKey get() = sp.getBoolean(K_LANGUAGE_KEY, false)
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
    val aiUrl get() = (sp.getString(K_AI_URL, "") ?: "").trim().trimEnd('/').ifEmpty { DEFAULT_AI_URL.trimEnd('/') }
    /** Empty = pick the first model the server has. */
    val aiModel get() = (sp.getString(K_AI_MODEL, "") ?: "").trim()
    fun setAiModel(m: String) = sp.edit().putString(K_AI_MODEL, m).apply()
    val aiKey get() = (sp.getString(K_AI_KEY, "") ?: "").trim().ifEmpty { BuildConfig.DEFAULT_AI_KEY }
    val aiTemperature get() = sp.getInt(K_AI_TEMPERATURE, 40) / 100.0
    val aiPersona get() = (sp.getString(K_AI_PERSONA, "") ?: "").trim()
    val aiStripButton get() = sp.getBoolean(K_AI_STRIP, true)
    val smartCompose get() = sp.getBoolean(K_SMART_COMPOSE, true)
    /** Let OmniKey learn your writing style for the AI features. */
    val aiLearn get() = sp.getBoolean(K_AI_LEARN, true)
    val learnedStyle get() = (sp.getString(K_LEARNED_STYLE, "") ?: "").trim()
    val translateTarget: String
        get() = sp.getString(K_TRANSLATE_TARGET, "English") ?: "English"

    // GIFs
    val giphyKey get() = (sp.getString(K_GIPHY_KEY, "") ?: "").trim().ifEmpty { BuildConfig.GIPHY_KEY }
    val gifRating get() = sp.getString(K_GIF_RATING, "pg-13") ?: "pg-13"

    fun setTranslateTarget(v: String) = sp.edit().putString(K_TRANSLATE_TARGET, v).apply()

    init {
        // One-time move to the slimmer, Gboard-sized defaults.
        if (!sp.getBoolean("defaults_v2", false)) {
            sp.edit().putBoolean(K_NUMBER_ROW, false).putInt(K_KEY_HEIGHT, 100).putBoolean("defaults_v2", true).apply()
        }
        // One-time: connect to your Ollama server and let OmniKey pick the model.
        if (!sp.getBoolean("defaults_v4", false)) {
            val e = sp.edit().putBoolean("defaults_v4", true)
            if ((sp.getString(K_AI_URL, "") ?: "").isBlank()) e.putString(K_AI_URL, DEFAULT_AI_URL)
            if ((sp.getString(K_AI_MODEL, "llama3.1") ?: "") == "llama3.1") e.putString(K_AI_MODEL, "")
            e.apply()
        }
        // One-time switch to the Gboard look.
        if (!sp.getBoolean("defaults_v3", false)) {
            val e = sp.edit().putBoolean("defaults_v3", true)
            if ((sp.getString(K_THEME, "midnight") ?: "midnight") == "midnight") e.putString(K_THEME, "gboard")
            e.apply()
        }
    }

    companion object {
        /** Your own Ollama server. */
        val DEFAULT_AI_URL: String = BuildConfig.DEFAULT_AI_URL
        /** Key row height at 100 %, same as Gboard's default. */
        const val BASE_KEY_HEIGHT_DP = 50f
        const val K_LANGUAGE_KEY = "language_key"
        const val K_FLOATING = "floating"
        const val K_SMART_COMPOSE = "smart_compose"
        const val K_AI_LEARN = "ai_learn"
        const val K_LEARNED_STYLE = "ai_learned_style"
        const val K_STYLE_SINCE = "ai_style_since"
        const val K_AUTOCORRECT_LEVEL = "autocorrect_level"
        const val K_NEXT_WORD = "next_word"
        const val K_EMOJI_SUGGEST = "emoji_suggestions"
        const val K_SHORTCUTS = "shortcuts_on"
        const val K_AUTO_SPACE_PUNCT = "auto_space_punctuation"
        const val K_KEY_GAP = "key_gap"
        const val K_KEY_RADIUS = "key_radius"
        const val K_LONG_PRESS = "long_press_ms"
        const val K_FONT = "key_font"
        const val K_LABEL_SIZE = "label_size"
        const val K_KEY_PREVIEW = "key_preview"
        const val K_SWIPE_TRAIL = "swipe_trail"
        const val K_CURSOR_SPEED = "cursor_speed"
        const val K_INCOGNITO_APPS = "incognito_apps"
        const val K_AI_TEMPERATURE = "ai_temperature"
        const val K_AI_PERSONA = "ai_persona"
        const val K_AI_STRIP = "ai_strip_button"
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
        /** Bumped by backup/restore/reset so the keyboard reloads learned data. */
        const val K_DATA_VERSION = "data_version"

        val LOOK_KEYS = setOf(
            K_THEME, K_KEY_BORDERS, K_KEY_OPACITY, K_CUSTOM_KEY, K_CUSTOM_TEXT,
            K_CUSTOM_ACCENT, K_BG_VERSION, K_KEY_HEIGHT, K_NUMBER_ROW, K_LANGUAGES,
            K_ONE_HANDED, K_HINTS, K_LANGUAGE_KEY, K_KEY_GAP, K_KEY_RADIUS, K_FONT, K_LABEL_SIZE
        )
    }
}
