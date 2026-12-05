package com.omnikey.keyboard.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.omnikey.keyboard.Prefs
import java.io.File

data class KeyboardTheme(
    val id: String,
    val name: String,
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val specialKey: Int,
    val text: Int,
    val hint: Int,
    val accent: Int,
    val stripBackground: Int,
    val keyBorder: Int,
    val backgroundImage: Bitmap? = null,
    /** Flat Gboard look: no shadows, pill-shaped ?123/enter, line icons, special-coloured enter. */
    val gboardStyle: Boolean = false,
) {
    /** Text that sits on top of the accent colour (enter key, chips). */
    val onAccent: Int get() = if (ColorUtils.calculateLuminance(accent) > 0.55) Color.BLACK else Color.WHITE
    val isDark: Boolean get() = ColorUtils.calculateLuminance(background) < 0.4
}

object Themes {
    private fun c(hex: String) = Color.parseColor(hex)

    private val gboardDark = KeyboardTheme("gboard_dark", "Gboard Dark", c("#1B1C21"), c("#2F3036"), c("#46474E"), c("#3E4559"), c("#E3E3E8"), c("#A3A6AE"), c("#A8C7FA"), c("#1B1C21"), c("#1B1C21"), gboardStyle = true)
    private val gboardLight = KeyboardTheme("gboard_light", "Gboard Light", c("#EDEFF5"), c("#FFFFFF"), c("#D6DAE2"), c("#D3DCEB"), c("#1F1F1F"), c("#5F6368"), c("#0B57D0"), c("#EDEFF5"), c("#EDEFF5"), gboardStyle = true)

    val presets: List<KeyboardTheme> = listOf(
        gboardDark.copy(id = "gboard", name = "Gboard (follows dark mode)"),
        gboardDark,
        gboardLight,
        KeyboardTheme("midnight", "Midnight", c("#12141A"), c("#262A34"), c("#3A4050"), c("#1C1F27"), c("#F2F4F8"), c("#8A90A0"), c("#7C5CFF"), c("#171A21"), c("#0B0C10")),
        KeyboardTheme("light", "Light", c("#E8EAEE"), c("#FFFFFF"), c("#D5D9E0"), c("#C9CED8"), c("#1B1E24"), c("#7A808C"), c("#2563EB"), c("#F1F3F6"), c("#B9BEC8")),
        KeyboardTheme("amoled", "AMOLED Black", c("#000000"), c("#111111"), c("#2A2A2A"), c("#0A0A0A"), c("#FFFFFF"), c("#777777"), c("#22D3EE"), c("#000000"), c("#000000")),
        KeyboardTheme("ocean", "Ocean", c("#0B2233"), c("#123A55"), c("#1D5578"), c("#0E2D44"), c("#E6F6FF"), c("#86B7D3"), c("#38BDF8"), c("#0A1E2D"), c("#061520")),
        KeyboardTheme("forest", "Forest", c("#14221A"), c("#1F3628"), c("#2E4E3A"), c("#182B20"), c("#E9F5EC"), c("#8DB49A"), c("#4ADE80"), c("#111D16"), c("#0A130E")),
        KeyboardTheme("sunset", "Sunset", c("#2A1420"), c("#45202F"), c("#5E2C40"), c("#361A27"), c("#FFEFF3"), c("#D49AAE"), c("#FB7185"), c("#24111B"), c("#170A11")),
        KeyboardTheme("candy", "Candy", c("#FCE7F3"), c("#FFFFFF"), c("#FBCFE8"), c("#F9A8D4"), c("#4A1D3A"), c("#A0668A"), c("#DB2777"), c("#FDF2F8"), c("#F0ABD0")),
        KeyboardTheme("neon", "Neon", c("#0A0014"), c("#170A2B"), c("#2A1250"), c("#10051F"), c("#E0FF4F"), c("#9D7BD8"), c("#FF2BD6"), c("#07000F"), c("#FF2BD6")),
        KeyboardTheme("nord", "Nord", c("#2E3440"), c("#3B4252"), c("#4C566A"), c("#353C4A"), c("#ECEFF4"), c("#A3ABBA"), c("#88C0D0"), c("#2B303B"), c("#242933")),
        KeyboardTheme("coffee", "Coffee", c("#2B211C"), c("#3E302A"), c("#56433A"), c("#342823"), c("#F5E9DF"), c("#B9A193"), c("#D4A373"), c("#251C18"), c("#1A1310")),
    )

    fun backgroundFile(context: Context) = File(context.filesDir, "keyboard_background.jpg")

    fun current(context: Context): KeyboardTheme {
        val prefs = Prefs(context)
        val base = when (prefs.themeId) {
            "custom" -> {
                val key = prefs.customKeyColor
                KeyboardTheme(
                    id = "custom", name = "Custom",
                    background = ColorUtils.blendARGB(key, Color.BLACK, 0.45f),
                    key = key,
                    keyPressed = ColorUtils.blendARGB(key, Color.WHITE, 0.2f),
                    specialKey = ColorUtils.blendARGB(key, Color.BLACK, 0.2f),
                    text = prefs.customTextColor,
                    hint = ColorUtils.setAlphaComponent(prefs.customTextColor, 140),
                    accent = prefs.customAccent,
                    stripBackground = ColorUtils.blendARGB(key, Color.BLACK, 0.5f),
                    keyBorder = ColorUtils.blendARGB(key, Color.BLACK, 0.6f),
                )
            }
            "gboard" -> {
                val night = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                (if (night) gboardDark else gboardLight).copy(id = "gboard")
            }
            else -> presets.firstOrNull { it.id == prefs.themeId } ?: presets.first()
        }
        val file = backgroundFile(context)
        if (!file.exists()) return base
        val bmp = runCatching {
            val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull() ?: return base
        // With a picture behind the keys, make the keys see-through so the picture shows.
        val alpha = (prefs.keyOpacity.coerceIn(0, 100) * 255 / 100)
        return base.copy(
            key = ColorUtils.setAlphaComponent(base.key, alpha),
            specialKey = ColorUtils.setAlphaComponent(base.specialKey, alpha),
            keyPressed = ColorUtils.setAlphaComponent(base.keyPressed, (alpha + 60).coerceAtMost(255)),
            stripBackground = ColorUtils.setAlphaComponent(base.stripBackground, (alpha * 0.8f).toInt()),
            backgroundImage = bmp,
        )
    }
}
