package com.omnikey.keyboard.panels

import android.content.Context

/** Emoji skin tones (Fitzpatrick modifiers), remembered per emoji like Gboard. */
object SkinTones {
    val tones = listOf("", "🏻", "🏼", "🏽", "🏾", "🏿")

    // Unicode "Emoji_Modifier_Base" code points
    private val bases: Set<Int> by lazy {
        val ranges = listOf(
            0x261D..0x261D, 0x26F9..0x26F9, 0x270A..0x270D, 0x1F385..0x1F385, 0x1F3C2..0x1F3C4, 0x1F3C7..0x1F3C7,
            0x1F3CA..0x1F3CC, 0x1F442..0x1F443, 0x1F446..0x1F450, 0x1F466..0x1F478, 0x1F47C..0x1F47C, 0x1F481..0x1F483,
            0x1F485..0x1F487, 0x1F48F..0x1F48F, 0x1F491..0x1F491, 0x1F4AA..0x1F4AA, 0x1F574..0x1F575, 0x1F57A..0x1F57A,
            0x1F590..0x1F590, 0x1F595..0x1F596, 0x1F645..0x1F647, 0x1F64B..0x1F64F, 0x1F6A3..0x1F6A3, 0x1F6B4..0x1F6B6,
            0x1F6C0..0x1F6C0, 0x1F6CC..0x1F6CC, 0x1F90C..0x1F90C, 0x1F90F..0x1F90F, 0x1F918..0x1F91F, 0x1F926..0x1F926,
            0x1F930..0x1F939, 0x1F93C..0x1F93E, 0x1F977..0x1F977, 0x1F9B5..0x1F9B6, 0x1F9B8..0x1F9B9, 0x1F9BB..0x1F9BB,
            0x1F9CD..0x1F9CF, 0x1F9D1..0x1F9DD, 0x1FAC3..0x1FAC5, 0x1FAF0..0x1FAF8,
        )
        ranges.flatMap { it.toList() }.toSet()
    }

    fun supports(emoji: String): Boolean {
        if (emoji.isEmpty()) return false
        val cp = emoji.codePointAt(0)
        // Only simple emoji (one person); couples and families stay as they are
        if (emoji.contains("‍") && emoji.codePoints().filter { it in bases }.count() > 1) return false
        return cp in bases
    }

    /** Puts [tone] right after the first character, dropping a following U+FE0F. */
    fun apply(emoji: String, tone: String): String {
        if (tone.isEmpty() || !supports(emoji)) return emoji
        val first = Character.charCount(emoji.codePointAt(0))
        var rest = emoji.substring(first)
        if (rest.startsWith("️")) rest = rest.substring(1)
        return emoji.substring(0, first) + tone + rest
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("emoji", Context.MODE_PRIVATE)
    fun saved(ctx: Context, base: String): String = sp(ctx).getString("tone_$base", "") ?: ""
    fun save(ctx: Context, base: String, tone: String) = sp(ctx).edit().putString("tone_$base", tone).apply()
    fun withSaved(ctx: Context, base: String) = apply(base, saved(ctx, base))
}
