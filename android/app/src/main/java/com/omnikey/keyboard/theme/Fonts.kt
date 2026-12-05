package com.omnikey.keyboard.theme

import android.graphics.Typeface

object Fonts {
    fun forId(id: String): Typeface = when (id) {
        "medium" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        "bold" -> Typeface.DEFAULT_BOLD
        "light" -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        "condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        "serif" -> Typeface.SERIF
        "mono" -> Typeface.MONOSPACE
        else -> Typeface.DEFAULT
    }
}
