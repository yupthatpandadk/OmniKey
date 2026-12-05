package com.omnikey.keyboard.settings

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.omnikey.keyboard.Prefs
import com.omnikey.keyboard.keyboard.Key
import com.omnikey.keyboard.keyboard.KeyboardView
import com.omnikey.keyboard.keyboard.Layouts
import com.omnikey.keyboard.theme.Themes

/** The start screen: setup status, a live preview of your keyboard, and all sections. */
class HomeFragment : Fragment() {

    data class Section(val icon: String, val title: String, val subtitle: String, val open: () -> Fragment)

    private val sections = listOf(
        Section("⌨️", "Typing", "Languages, autocorrect, swipe") { SectionFragment.of(SectionFragment.TYPING) },
        Section("🧠", "Smart typing", "Predictions, emoji, learning") { SectionFragment.of(SectionFragment.SMART) },
        Section("🎨", "Look & themes", "Themes, colour wheel, photo, keys") { SectionFragment.of(SectionFragment.LOOK) },
        Section("📳", "Layout & feel", "Height, one-handed, vibration") { SectionFragment.of(SectionFragment.FEEL) },
        Section("✨", "AI & translate", "Server, style, creativity") { SectionFragment.of(SectionFragment.AI) },
        Section("⭐", "Saved AI prompts", "Your own AI buttons") { ListEditorFragment.of(ListEditorFragment.PROMPTS) },
        Section("⚡", "Text shortcuts", "brb → be right back") { ListEditorFragment.of(ListEditorFragment.SHORTCUTS) },
        Section("🎞️", "GIFs & stickers", "GIPHY key, my stickers") { SectionFragment.of(SectionFragment.GIFS) },
        Section("📋", "Clipboard", "History and pins") { SectionFragment.of(SectionFragment.CLIPBOARD) },
        Section("🔒", "Privacy & backup", "Incognito apps, backup, reset") { SectionFragment.of(SectionFragment.PRIVACY) },
    )

    private lateinit var status: TextView
    private lateinit var setupButtons: LinearLayout
    private lateinit var previewHost: FrameLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun attr(id: Int) = MaterialColors.getColor(requireContext(), id, 0)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }

        // --- status card
        val statusCard = card(ctx)
        val statusCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)) }
        status = TextView(ctx).apply { textSize = 15f; setTypeface(typeface, Typeface.BOLD) }
        statusCol.addView(status)
        setupButtons = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        setupButtons.addView(MaterialButton(ctx).apply {
            text = "1. Turn on"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        setupButtons.addView(MaterialButton(ctx).apply {
            text = "2. Choose"
            setOnClickListener { (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statusCol.addView(setupButtons)
        statusCard.addView(statusCol)
        col.addView(statusCard, cardParams())

        // --- live preview
        col.addView(header(ctx, "Preview"))
        val previewCard = card(ctx)
        val previewCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        previewHost = FrameLayout(ctx)
        previewCol.addView(previewHost)
        previewCol.addView(EditText(ctx).apply {
            hint = "Try your keyboard here…"
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = null
        })
        previewCard.addView(previewCol)
        col.addView(previewCard, cardParams())

        // --- sections grid
        col.addView(header(ctx, "Settings"))
        val grid = GridLayout(ctx).apply { columnCount = 2 }
        sections.forEach { s ->
            val c = card(ctx).apply {
                isClickable = true
                isFocusable = true
                setOnClickListener { (activity as? MainActivity)?.open(s.open(), s.title) }
            }
            val inner = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                minimumHeight = dp(112)
            }
            inner.addView(TextView(ctx).apply { text = s.icon; textSize = 26f })
            inner.addView(TextView(ctx).apply {
                text = s.title; textSize = 15f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(6), 0, dp(2))
            })
            inner.addView(TextView(ctx).apply {
                text = s.subtitle; textSize = 12f
                setTextColor(attr(com.google.android.material.R.attr.colorOnSurfaceVariant))
            })
            c.addView(inner)
            grid.addView(c, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0
                setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
        col.addView(grid)

        col.addView(TextView(ctx).apply {
            text = "OmniKey ${runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""}"
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
            setTextColor(attr(com.google.android.material.R.attr.colorOnSurfaceVariant))
        })

        return ScrollView(ctx).apply { addView(col) }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        buildPreview()
    }

    private fun card(ctx: Context) = MaterialCardView(ctx).apply {
        radius = dp(18).toFloat()
        cardElevation = 0f
        strokeWidth = 0
        setCardBackgroundColor(attr(com.google.android.material.R.attr.colorSurfaceContainerHigh))
    }

    private fun cardParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        setMargins(dp(4), dp(6), dp(4), dp(6))
    }

    private fun header(ctx: Context, text: String) = TextView(ctx).apply {
        this.text = text
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(attr(androidx.appcompat.R.attr.colorPrimary))
        setPadding(dp(8), dp(18), 0, dp(4))
    }

    private fun updateStatus() {
        val ctx = context ?: return
        val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == ctx.packageName }
        val current = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        val selected = current.startsWith("${ctx.packageName}/")
        status.text = when {
            selected -> "✅ OmniKey is your keyboard"
            enabled -> "Almost there: choose OmniKey as your keyboard"
            else -> "👋 Turn on OmniKey to get started"
        }
        setupButtons.visibility = if (selected) View.GONE else View.VISIBLE
    }

    /** A real (non-typing) copy of the keyboard with your current look. */
    private fun buildPreview() {
        val ctx = context ?: return
        val prefs = Prefs(ctx)
        val theme = Themes.current(ctx)
        previewHost.removeAllViews()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(theme.background)
        }
        // mock suggestion strip
        val strip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(theme.stripBackground)
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf("Hello", "Hey", "Hi", "👋").forEachIndexed { i, s ->
            strip.addView(TextView(ctx).apply {
                text = s
                setTextColor(theme.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
                if (i == 0) setTypeface(typeface, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        box.addView(strip)
        val kv = KeyboardView(ctx, object : KeyboardView.Listener {
            override fun onKey(key: Key) {}
            override fun onText(text: String) {}
            override fun onSwipe(path: String) {}
            override fun onCursor(steps: Int) {}
            override fun onSpaceLongPress() {}
            override fun onPress() {}
            override fun enterLabel() = "⏎"
            override fun spaceLabel() = if (prefs.currentLanguage == "da") "Dansk" else "English"
        }).apply {
            this.theme = theme
            keyHeightPx = (dp(Prefs.BASE_KEY_HEIGHT_DP.toInt()) * prefs.keyHeightPercent / 100f * 0.85f).toInt()
            keyGapDp = prefs.keyGapDp.toFloat()
            keyRadiusDp = prefs.keyRadiusDp.toFloat()
            labelScale = prefs.labelSizePercent / 100f * 0.9f
            keyBorders = prefs.keyBorders
            showHints = prefs.showKeyHints
            oneHanded = prefs.oneHanded
            keyTypeface = com.omnikey.keyboard.theme.Fonts.forId(prefs.font)
            layout = Layouts.letters(prefs.currentLanguage, prefs.numberRow, prefs.languageKey && prefs.languages.size > 1)
        }
        box.addView(kv)
        previewHost.addView(box)
    }
}
