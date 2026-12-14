package com.omnikey.keyboard

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import com.omnikey.keyboard.keyboard.Key
import com.omnikey.keyboard.keyboard.KeyType
import com.omnikey.keyboard.keyboard.KeyboardLayout
import com.omnikey.keyboard.keyboard.KeyboardView
import com.omnikey.keyboard.keyboard.Layouts
import com.omnikey.keyboard.keyboard.ShiftState
import com.omnikey.keyboard.panels.AiPanel
import com.omnikey.keyboard.panels.ClipboardPanel
import com.omnikey.keyboard.panels.ClipboardStore
import com.omnikey.keyboard.panels.EmojiPanel
import com.omnikey.keyboard.panels.GifPanel
import com.omnikey.keyboard.panels.Panel
import com.omnikey.keyboard.panels.ToolsPanel
import com.omnikey.keyboard.panels.Ui
import com.omnikey.keyboard.settings.MainActivity
import com.omnikey.keyboard.ai.AiClient
import com.omnikey.keyboard.panels.ChatPanel
import com.omnikey.keyboard.text.Dictionary
import com.omnikey.keyboard.text.EmojiSuggest
import com.omnikey.keyboard.text.NextWordModel
import com.omnikey.keyboard.text.PromptStore
import com.omnikey.keyboard.text.ShortcutStore
import com.omnikey.keyboard.theme.KeyboardTheme
import com.omnikey.keyboard.theme.Themes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One thing shown in the suggestion strip. */
data class StripItem(val text: String, val kind: Kind) {
    enum class Kind { WORD, TYPED, PREDICTION, EMOJI, SHORTCUT, AI, REPLACE }
}

class OmniKeyService : android.inputmethodservice.InputMethodService(), KeyboardView.Listener {

    lateinit var prefs: Prefs; private set
    lateinit var clipStore: ClipboardStore; private set
    lateinit var shortcuts: ShortcutStore; private set
    lateinit var prompts: PromptStore; private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var kbTheme: KeyboardTheme = Themes.presets.first(); private set

    private lateinit var root: LinearLayout
    /** Full-window holder so the keyboard can float; touches outside it go to the app. */
    private lateinit var outer: FrameLayout
    private lateinit var floatHandle: View
    private lateinit var strip: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var panelHost: FrameLayout
    private lateinit var keyboard: KeyboardView

    private val dictionaries = HashMap<String, Dictionary>()
    private val dictionary: Dictionary? get() = dictionaries[prefs.currentLanguage]
    private val nextWords = HashMap<String, NextWordModel>()
    private val nextWordModel: NextWordModel? get() = nextWords[prefs.currentLanguage]

    // Panels
    private val panels by lazy {
        mapOf(
            "emoji" to EmojiPanel(this), "gif" to GifPanel(this), "clipboard" to ClipboardPanel(this),
            "tools" to ToolsPanel(this), "ai" to AiPanel(this, translate = false), "translate" to AiPanel(this, translate = true),
            "chat" to ChatPanel(this), "more" to com.omnikey.keyboard.panels.MorePanel(this),
            "emoticons" to com.omnikey.keyboard.panels.EmoticonsPanel(this),
            "voice" to com.omnikey.keyboard.panels.VoicePanel(this),
        )
    }
    private var openPanel: String? = null
    val currentPanel: String? get() = openPanel

    // Typing state
    private val composing = StringBuilder()
    private var shiftState = ShiftState.OFF
    private var lastShiftTap = 0L
    private var lastSpaceTime = 0L
    private var swipePendingSpace = false
    /** (original word, corrected word) right after an autocorrect, for undo with backspace. */
    private var lastAutoCorrect: Pair<String, String>? = null
    /** After backspacing into a corrected word: what you originally typed (shown as an undo suggestion). */
    private var recomposedOriginal: String? = null
    private var recomposeTime = 0L
    private var suggestions: List<StripItem> = emptyList()
    /** True right after OmniKey itself added a space (picked suggestion / punctuation). */
    private var autoSpaceAdded = false
    // ✨ in the strip: AI finishes your sentence
    private var aiBusy = false
    private var aiJob: Job? = null
    // 🌐 live translate while typing
    var liveTranslate: String? = null; private set
    private var liveResult: String? = null
    private var liveBusy = false
    private var liveJob: Job? = null
    private var suggestJob: Job? = null
    private var currentLayout: KeyboardLayout? = null
    private var settingsDirty = true
    private var dataVersion = 0L

    // Internal text field (emoji / GIF search, AI prompt) typed with our own keys
    private class InternalInput(val hint: String, val text: StringBuilder, val returnTo: String?, val onDone: (String) -> Unit)
    private var internal: InternalInput? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> settingsDirty = true }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { onClipChanged() }
    /** Just-copied text shown as a chip in the toolbar, like Gboard. */
    private var recentClip: String? = null
    private var recentClipTime = 0L

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        clipStore = ClipboardStore(this)
        styleMemory = com.omnikey.keyboard.text.StyleMemory(this)
        shortcuts = ShortcutStore(this)
        prompts = PromptStore(this)
        dataVersion = prefs.sp.getLong(Prefs.K_DATA_VERSION, 0)
        prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).addPrimaryClipChangedListener(clipListener)
        loadDictionaries()
    }

    override fun onDestroy() {
        prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener)
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).removePrimaryClipChangedListener(clipListener)
        if (dataVersion == prefs.sp.getLong(Prefs.K_DATA_VERSION, 0)) {
            dictionaries.values.forEach { it.save() }
            nextWords.values.forEach { it.save() }
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun loadDictionaries() {
        prefs.languages.forEach { lang ->
            if (!dictionaries.containsKey(lang)) {
                val d = Dictionary(this, lang)
                dictionaries[lang] = d
                scope.launch(Dispatchers.IO) { d.load() }
            }
            if (!nextWords.containsKey(lang)) {
                val m = NextWordModel(this, lang)
                nextWords[lang] = m
                scope.launch(Dispatchers.IO) { m.load() }
            }
        }
    }

    override fun onCreateInputView(): View {
        root = Ui.column(this)
        strip = Ui.row(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(47f))
            setPadding(dp(4f), 0, dp(4f), 0)
        }
        keyboard = KeyboardView(this, this)
        panelHost = FrameLayout(this).apply { visibility = View.GONE }
        content = FrameLayout(this).apply {
            addView(keyboard, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(panelHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        // Let key pop-ups draw above the top row, over the strip (like Gboard)
        root.clipChildren = false
        content.clipChildren = false
        keyboard.overflowTopPx = dp(47f).toFloat()
        root.addView(strip)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // Keep the keys above the phone's navigation bar (Android 15 draws keyboards edge-to-edge).
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            insetNavBottom = navBottomFrom(insets)
            applyNavPadding()
            insets
        }
        // Floating mode: a drag handle under the keys, like Gboard
        floatHandle = FrameLayout(this).apply {
            visibility = View.GONE
            addView(View(this@OmniKeyService).apply {
                background = Ui.rounded(ColorUtils.setAlphaComponent(kbTheme.text, 120), dp(3f).toFloat())
            }, FrameLayout.LayoutParams(dp(56f), dp(5f), Gravity.CENTER))
            setOnTouchListener(FloatDrag())
        }
        root.addView(floatHandle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22f)))
        outer = FrameLayout(this).apply { clipChildren = false }
        outer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        settingsDirty = true
        applySettings()
        return outer
    }

    // ------------------------------------------------------------------ floating keyboard

    fun toggleFloating() {
        prefs.floating = !prefs.floating
        closePanel()
        applyFloating()
    }

    private fun applyFloating() {
        if (!::outer.isInitialized) return
        val floating = prefs.floating
        val dm = resources.displayMetrics
        val lpOuter = outer.layoutParams ?: ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lpOuter.height = if (floating) dm.heightPixels else ViewGroup.LayoutParams.WRAP_CONTENT
        outer.layoutParams = lpOuter
        val lp = root.layoutParams as FrameLayout.LayoutParams
        if (floating) {
            lp.width = (dm.widthPixels * 0.82f).toInt()
            lp.gravity = Gravity.TOP or Gravity.START
            root.background = Ui.rounded(kbTheme.background, dp(22f).toFloat())
            root.clipToOutline = true
            root.elevation = dp(8f).toFloat()
            val x = if (prefs.floatX >= 0) prefs.floatX else (dm.widthPixels - lp.width) / 2f
            val y = if (prefs.floatY >= 0) prefs.floatY else dm.heightPixels * 0.45f
            root.translationX = x; root.translationY = y
            floatHandle.visibility = View.VISIBLE
            keyboard.oneHanded = "off"
        } else {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            lp.gravity = Gravity.BOTTOM
            root.setBackgroundColor(kbTheme.background)
            root.clipToOutline = false
            root.elevation = 0f
            root.translationX = 0f; root.translationY = 0f
            floatHandle.visibility = View.GONE
            keyboard.oneHanded = prefs.oneHanded
        }
        root.layoutParams = lp
        applyNavPadding()
        root.post { clampFloat() }
    }

    /** Keep the floating keyboard fully on screen. */
    private fun clampFloat() {
        if (!prefs.floating || outer.height == 0) return
        root.translationX = root.translationX.coerceIn(0f, (outer.width - root.width).toFloat().coerceAtLeast(0f))
        root.translationY = root.translationY.coerceIn(0f, (outer.height - root.height - insetNavBottom).toFloat().coerceAtLeast(0f))
    }

    private inner class FloatDrag : View.OnTouchListener {
        private var lastX = 0f; private var lastY = 0f
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { lastX = e.rawX; lastY = e.rawY }
                android.view.MotionEvent.ACTION_MOVE -> {
                    root.translationX += e.rawX - lastX
                    root.translationY += e.rawY - lastY
                    lastX = e.rawX; lastY = e.rawY
                    clampFloat()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    prefs.floatX = root.translationX; prefs.floatY = root.translationY
                    root.requestLayout() // update the touchable area
                }
            }
            return true
        }
    }

    override fun onComputeInsets(outInsets: android.inputmethodservice.InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        if (!::outer.isInitialized || !prefs.floating || !root.isLaidOut) return
        // The app keeps its full size; only the floating keyboard takes touches.
        val o = IntArray(2); outer.getLocationInWindow(o)
        val bottom = o[1] + outer.height
        outInsets.contentTopInsets = bottom
        outInsets.visibleTopInsets = bottom
        val r = IntArray(2); root.getLocationInWindow(r)
        outInsets.touchableInsets = android.inputmethodservice.InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(r[0], r[1], r[0] + root.width, r[1] + root.height)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyNavPadding()
        root.post { applyNavPadding() }
        if (settingsDirty) applySettings()
        composing.clear()
        swipePendingSpace = false
        lastAutoCorrect = null
        autoSpaceAdded = false
        internal = null
        liveJob?.cancel(); liveTranslate = null; liveResult = null
        aiJob?.cancel(); aiBusy = false
        closePanel()
        captureClipboard()
        chooseLayoutFor(info)
        updateShiftFromContext()
        updateSuggestions()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        sentenceSnapshot?.let { saveSentence(currentSentence() ?: it) }
        if (composing.isNotEmpty()) currentInputConnection?.finishComposingText()
        composing.clear()
        dictionaries.values.forEach { it.save() }
        nextWords.values.forEach { it.save() }
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // Field emptied (message sent): keep the sentence you just wrote for style learning
        if (newSelStart == 0 && newSelEnd == 0 && sentenceSnapshot != null &&
            currentInputConnection?.getTextBeforeCursor(1, 0).isNullOrEmpty() &&
            currentInputConnection?.getTextAfterCursor(1, 0).isNullOrEmpty()
        ) saveSentence(sentenceSnapshot)
        // Updates that were already on their way when we picked a word back up are stale.
        if (android.os.SystemClock.uptimeMillis() - recomposeTime < 250) return
        // The user tapped somewhere else in the text: drop our composing word.
        if (composing.isNotEmpty() && (candidatesStart == -1 || newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            recomposedOriginal = null
            composing.clear()
            currentInputConnection?.finishComposingText()
            swipePendingSpace = false
            updateSuggestions()
        }
        if (composing.isEmpty()) updateShiftFromContext()
        // Cursor placed in/at a word (you tapped there): show suggestions for that word, like Gboard
        if (composing.isEmpty() && newSelStart == newSelEnd && (newSelStart != oldSelStart || newSelEnd != oldSelEnd) &&
            candidatesStart == -1 && !swipePendingSpace && internal == null && openPanel == null
        ) suggestForWordAtCursor()
    }

    /** The word the cursor sits in: text before and after the cursor. */
    private var cursorWord: Triple<String, Int, Int>? = null

    private fun suggestForWordAtCursor() {
        cursorWord = null
        if (!wantsSuggestions()) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(48, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(48, 0)?.toString().orEmpty()
        val left = Regex("[\\p{L}\\p{N}'-]+$").find(before)?.value.orEmpty()
        val right = Regex("^[\\p{L}\\p{N}'-]+").find(after)?.value.orEmpty()
        if (left.isEmpty() && right.isEmpty()) return
        if (right.isEmpty()) {
            // At the end of a word: make it editable again (keep typing or pick a suggestion)
            recomposeBeforeCursor(null)
            if (composing.isNotEmpty()) updateSuggestions()
            return
        }
        // At the start or in the middle: offer replacements for the whole word
        val word = left + right
        cursorWord = Triple(word, left.length, right.length)
        val d = dictionary ?: return
        suggestJob?.cancel()
        suggestJob = scope.launch {
            delay(40)
            val words = withContext(Dispatchers.Default) {
                val fix = if (prefs.autoCorrect && !isLiteralField()) d.autoCorrect(word, prefs.autoCorrectLevel) else null
                (listOfNotNull(fix) + d.suggest(word, 4).map { it.word }).filter { !it.equals(word, ignoreCase = false) }.distinct()
            }
            if (cursorWord?.first != word) return@launch
            suggestions = listOf(StripItem(word, StripItem.Kind.TYPED)) + words.take(2).map { StripItem(it, StripItem.Kind.REPLACE) }
            renderStrip()
        }
    }

    // ------------------------------------------------------------------ settings & look

    private fun applySettings() {
        if (!::root.isInitialized) return
        settingsDirty = false
        val dv = prefs.sp.getLong(Prefs.K_DATA_VERSION, 0)
        if (dv != dataVersion) {
            // Backup restored / data reset in settings: drop what we have in memory without saving it.
            dataVersion = dv
            dictionaries.clear(); nextWords.clear()
            clipStore = ClipboardStore(this)
        }
        loadDictionaries()
        kbTheme = Themes.current(this)
        val t = kbTheme
        root.setBackgroundColor(t.background)
        strip.setBackgroundColor(t.stripBackground)
        keyboard.theme = t
        keyboard.swipeEnabled = prefs.swipeTyping
        keyboard.showHints = prefs.showKeyHints
        keyboard.keyBorders = prefs.keyBorders
        keyboard.keyHeightPx = (dp(Prefs.BASE_KEY_HEIGHT_DP) * prefs.keyHeightPercent / 100f).toInt()
        keyboard.oneHanded = if (prefs.floating) "off" else prefs.oneHanded
        keyboard.keyGapDp = prefs.keyGapDp.toFloat()
        keyboard.keyRadiusDp = prefs.keyRadiusDp.toFloat()
        keyboard.labelScale = prefs.labelSizePercent / 100f
        keyboard.showPreview = prefs.keyPreview
        keyboard.showTrail = prefs.swipeTrail
        keyboard.longPressMs = prefs.longPressMs.toLong()
        keyboard.cursorStepDp = prefs.cursorSpeed.toFloat()
        keyboard.keyTypeface = com.omnikey.keyboard.theme.Fonts.forId(prefs.font)
        runCatching { window?.window?.navigationBarColor = t.background }
        applyFloating()
        currentInputEditorInfo?.let { chooseLayoutFor(it) } ?: setLayout(lettersLayout())
        renderStrip()
    }

    fun refreshLook() { settingsDirty = true; applySettings() }

    // ------------------------------------------------------------------ space for the navigation bar

    /** Bottom navigation inset reported to our view (0 on some phones). */
    private var insetNavBottom = 0

    private fun navBottomFrom(insets: androidx.core.view.WindowInsetsCompat): Int {
        val types = androidx.core.view.WindowInsetsCompat.Type.navigationBars() or
            androidx.core.view.WindowInsetsCompat.Type.tappableElement()
        return maxOf(insets.getInsets(types).bottom, insets.getInsetsIgnoringVisibility(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom)
    }

    /**
     * Android 15 draws keyboards edge-to-edge, and the ⌄ / keyboard-switch buttons
     * sit on top of the bottom row. Add empty space under the keys for them, like Gboard.
     */
    private fun applyNavPadding() {
        if (!::root.isInitialized) return
        var bottom = insetNavBottom
        // Insets as the whole window sees them
        runCatching {
            window?.window?.decorView?.rootWindowInsets?.let {
                bottom = maxOf(bottom, navBottomFrom(androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(it)))
            }
        }
        // Some phones report nothing to keyboards: fall back to the system's own bar height.
        if (bottom == 0 && Build.VERSION.SDK_INT >= 35) {
            bottom = systemDimen("navigation_bar_frame_height").takeIf { it > 0 } ?: systemDimen("navigation_bar_height")
        }
        if (::outer.isInitialized && prefs.floating) bottom = 0
        if (root.paddingBottom != bottom) root.setPadding(0, 0, 0, bottom)
    }

    @android.annotation.SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun systemDimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }


    private fun lettersLayout() = Layouts.letters(prefs.currentLanguage, prefs.numberRow, prefs.languageKey && prefs.languages.size > 1)

    private fun setLayout(l: KeyboardLayout) {
        currentLayout = l
        keyboard.layout = l
        keyboard.shift = shiftState
    }

    private fun chooseLayoutFor(info: EditorInfo) {
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        setLayout(
            when (cls) {
                InputType.TYPE_CLASS_NUMBER -> Layouts.numberPad(false)
                InputType.TYPE_CLASS_PHONE -> Layouts.numberPad(true)
                InputType.TYPE_CLASS_DATETIME -> Layouts.symbols()
                else -> lettersLayout()
            }
        )
    }

    /** Height of the key area, so panels can match it exactly. */
    fun panelHeight(): Int {
        val rows = lettersLayout().rows.size
        return rows * keyboard.keyHeightPx + dp(8f)
    }

    // ------------------------------------------------------------------ the strip (suggestions / tools)

    private fun renderStrip() {
        if (!::strip.isInitialized) return
        strip.removeAllViews()
        val t = kbTheme
        val inp = internal
        val live = liveTranslate
        when {
            inp != null -> {
                strip.addView(stripButton("✕") { finishInternal(false) })
                val field = TextView(this).apply {
                    text = if (inp.text.isEmpty()) inp.hint else inp.text.toString() + "│"
                    setTextColor(if (inp.text.isEmpty()) t.hint else t.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    gravity = Gravity.CENTER_VERTICAL
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.START
                    setPadding(dp(12f), 0, dp(12f), 0)
                    background = Ui.rounded(t.key, dp(18f).toFloat())
                }
                strip.addView(field, LinearLayout.LayoutParams(0, dp(36f), 1f))
                strip.addView(stripButton("✓", accent = true) { finishInternal(true) })
            }
            live != null && openPanel == null -> {
                strip.addView(stripButton("✕") { stopLiveTranslate() })
                val result = liveResult
                val tv = TextView(this).apply {
                    text = when {
                        liveBusy -> "🌐 Translating into $live…"
                        result != null -> result
                        else -> "🌐 Type, and it's translated into $live"
                    }
                    setTextColor(if (result != null && !liveBusy) t.text else t.hint)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    gravity = Gravity.CENTER_VERTICAL
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(10f), 0, dp(10f), 0)
                    background = Ui.ripple(Ui.rounded(t.key, dp(12f).toFloat()), t)
                    setOnClickListener { useLiveResult() }
                }
                strip.addView(tv, LinearLayout.LayoutParams(0, dp(40f), 1f))
                strip.addView(stripButton("✓", accent = true) { useLiveResult() })
            }
            openPanel == null && composing.isEmpty() && recentClipFresh() -> {
                // Gboard: "📋 just copied text" chip — tap to paste
                val I = com.omnikey.keyboard.ui.Icons
                strip.addView(com.omnikey.keyboard.ui.IconView(this, I.GRID, t.text, 0, 22f).apply {
                    background = Ui.ripple(Ui.rounded(0, dp(20f).toFloat()), t)
                    setOnClickListener { feedback(); onToolTapped("more") }
                }, LinearLayout.LayoutParams(dp(48f), dp(42f)))
                strip.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                val clipText = recentClip.orEmpty()
                val chip = Ui.row(this).apply {
                    setPadding(dp(12f), 0, dp(16f), 0)
                    background = Ui.ripple(Ui.rounded(t.specialKey, dp(20f).toFloat()), t)
                    addView(com.omnikey.keyboard.ui.IconView(this@OmniKeyService, I.CLIPBOARD, t.text, 0, 18f), LinearLayout.LayoutParams(dp(24f), dp(24f)))
                    addView(TextView(this@OmniKeyService).apply {
                        text = clipText.replace(Regex("\\s+"), " ").trim()
                        setTextColor(t.text)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        maxWidth = dp(190f)
                        setPadding(dp(8f), 0, 0, 0)
                    })
                    setOnClickListener {
                        feedback()
                        commitComposing()
                        commit(clipText)
                        recentClip = null
                        updateShiftFromContext(); updateSuggestions()
                    }
                    setOnLongClickListener { recentClip = null; renderStrip(); true }
                }
                strip.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40f)))
                strip.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                strip.addView(com.omnikey.keyboard.ui.IconView(this, I.MIC, t.text, t.specialKey, 24f).apply {
                    setOnClickListener { feedback(); onToolTapped("voice") }
                }, LinearLayout.LayoutParams(dp(54f), dp(40f)).apply { marginEnd = dp(2f) })
            }
            openPanel == null && (suggestions.isNotEmpty() || aiBusy) -> {
                strip.addView(com.omnikey.keyboard.ui.IconView(this, com.omnikey.keyboard.ui.Icons.GRID, t.text, 0, 20f).apply {
                    background = Ui.ripple(Ui.rounded(0, dp(20f).toFloat()), t)
                    setOnClickListener { feedback(); suggestions = emptyList(); aiJob?.cancel(); aiBusy = false; renderStrip() }
                }, LinearLayout.LayoutParams(dp(44f), dp(40f)))
                val list = suggestions.filter { it.kind != StripItem.Kind.EMOJI }
                // Like Gboard: the best guess sits in the middle
                // (what you typed, when unknown, stays on the left like Gboard)
                val words = when {
                    list.size != 3 -> list
                    list[0].kind == StripItem.Kind.TYPED -> list
                    else -> listOf(list[1], list[0], list[2])
                }
                val bestIndex = if (list.size == 3) 1 else 0
                words.forEachIndexed { i, item ->
                    if (i > 0) strip.addView(View(this).apply { setBackgroundColor(ColorUtils.setAlphaComponent(t.hint, 80)) },
                        LinearLayout.LayoutParams(dp(1f), dp(22f)))
                    val tv = TextView(this).apply {
                        text = when (item.kind) {
                            StripItem.Kind.SHORTCUT -> "→ ${item.text}"
                            StripItem.Kind.AI -> "✨ ${item.text}"
                            else -> item.text
                        }
                        setTextColor(if (item.kind == StripItem.Kind.PREDICTION) ColorUtils.blendARGB(t.text, t.hint, 0.25f) else t.text)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (i == bestIndex && words.size > 1) 17f else 16f)
                        if (i == bestIndex && item.kind != StripItem.Kind.TYPED) setTypeface(typeface, android.graphics.Typeface.BOLD)
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(4f), 0, dp(4f), 0)
                        background = Ui.ripple(Ui.rounded(0, dp(8f).toFloat()), t)
                        setOnClickListener { pickItem(item) }
                        if (item.kind == StripItem.Kind.WORD || item.kind == StripItem.Kind.TYPED || item.kind == StripItem.Kind.PREDICTION) {
                            setOnLongClickListener { offerForget(item.text); true }
                        }
                    }
                    strip.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
                }
                if (words.isEmpty()) strip.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                suggestions.firstOrNull { it.kind == StripItem.Kind.EMOJI }?.let { e ->
                    strip.addView(TextView(this).apply {
                        text = e.text
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                        gravity = Gravity.CENTER
                        background = Ui.ripple(Ui.rounded(0, dp(8f).toFloat()), t)
                        setOnClickListener { pickItem(e) }
                    }, LinearLayout.LayoutParams(dp(42f), ViewGroup.LayoutParams.MATCH_PARENT))
                }
                if (aiStripAvailable()) strip.addView(stripButton(if (aiBusy) "⏳" else "✨") { requestAiCompletion() })
            }
            else -> {
                // Gboard-style toolbar: line icons, ✨ in a circle on the right
                val I = com.omnikey.keyboard.ui.Icons
                // Exactly Gboard's toolbar: ⊞ · clipboard · translate · settings, mic on the right
                val tools = listOf("more" to I.GRID, "clipboard" to I.CLIPBOARD, "translate" to I.TRANSLATE, "settings" to I.SETTINGS)
                tools.forEach { (id, icon) ->
                    val selected = openPanel == id
                    val v: View = if (id == "gif") TextView(this).apply {
                        text = "GIF"
                        setTextColor(if (selected) t.onAccent else t.text)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        gravity = Gravity.CENTER
                        background = if (selected) Ui.rounded(t.accent, dp(6f).toFloat())
                        else Ui.rounded(0, dp(5f).toFloat(), t.text, dp(1.6f))
                    } else com.omnikey.keyboard.ui.IconView(this, icon, if (selected) t.onAccent else t.text,
                        if (selected) t.accent else 0, 21f)
                    val cell = FrameLayout(this).apply {
                        background = Ui.ripple(Ui.rounded(0, dp(20f).toFloat()), t)
                        setOnClickListener { feedback(); onToolTapped(id) }
                        if (id == "gif") addView(v, FrameLayout.LayoutParams(dp(30f), dp(20f), Gravity.CENTER))
                        else addView(v, FrameLayout.LayoutParams(dp(40f), dp(40f), Gravity.CENTER))
                    }
                    strip.addView(cell, LinearLayout.LayoutParams(0, dp(42f), 1f))
                }
                // Gboard: microphone in a circle on the right
                val micOn = openPanel == "voice"
                val mic = com.omnikey.keyboard.ui.IconView(this, I.MIC, if (micOn) t.onAccent else t.text,
                    if (micOn) t.accent else t.specialKey, 22f).apply {
                    setOnClickListener { feedback(); onToolTapped("voice") }
                }
                strip.addView(mic, LinearLayout.LayoutParams(dp(54f), dp(40f)).apply { marginStart = dp(4f); marginEnd = dp(2f) })
            }
        }
    }

    private fun stripButton(label: String, accent: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTextColor(if (accent) kbTheme.onAccent else kbTheme.text)
        gravity = Gravity.CENTER
        background = Ui.ripple(Ui.rounded(if (accent) kbTheme.accent else 0, dp(18f).toFloat()), kbTheme)
        setOnClickListener { feedback(); onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(44f), dp(36f)).apply { marginStart = dp(2f); marginEnd = dp(2f) }
    }

    private fun onToolTapped(id: String) {
        if (id == "settings") { openSettings(); return }
        if (openPanel == id) closePanel() else showPanel(id)
    }

    fun openSettings() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun offerForget(word: String) {
        val d = dictionary ?: return
        d.forget(word)
        toast("“$word” won't be learned any more")
    }

    // ------------------------------------------------------------------ AI in the strip & live translate

    private fun aiStripAvailable() = prefs.aiStripButton && prefs.aiUrl.isNotEmpty() && !isIncognito()

    private fun requestAiCompletion() {
        if (aiBusy) { aiJob?.cancel(); aiBusy = false; renderStrip(); return }
        val ic = currentInputConnection ?: return
        commitComposing()
        val before = ic.getTextBeforeCursor(1500, 0)?.toString().orEmpty()
        if (before.isBlank()) { toast("Type a few words first"); return }
        aiBusy = true
        suggestions = emptyList()
        renderStrip()
        aiJob = scope.launch {
            try {
                val r = AiClient(prefs).continueText(before, if (prefs.aiLearn) styleMemory.recent(6) else emptyList())
                suggestions = if (r.isNotBlank()) listOf(StripItem(r, StripItem.Kind.AI)) else emptyList()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: "AI error")
            } finally {
                aiBusy = false
                renderStrip()
            }
        }
    }

    fun startLiveTranslate(target: String) {
        liveTranslate = target
        liveResult = null
        closePanel()
        scheduleLiveTranslate(immediate = true)
    }

    fun stopLiveTranslate() {
        liveJob?.cancel()
        liveTranslate = null; liveResult = null; liveBusy = false
        renderStrip()
    }

    private fun useLiveResult() {
        val r = liveResult ?: return
        if (r.startsWith("⚠️")) return
        commitComposing()
        replaceFieldText(r, false)
        stopLiveTranslate()
    }

    private fun scheduleLiveTranslate(immediate: Boolean = false) {
        val target = liveTranslate ?: return
        liveJob?.cancel()
        liveJob = scope.launch {
            if (!immediate) delay(900)
            val text = peekFieldText()
            if (text.isBlank()) { liveResult = null; renderStrip(); return@launch }
            liveBusy = true; renderStrip()
            liveResult = try {
                AiClient(prefs).translate(text, target)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                "⚠️ ${e.message}"
            }
            liveBusy = false
            renderStrip()
        }
    }

    /** Whole field text including the word being typed, without finishing it. */
    private fun peekFieldText(): String {
        val ic = currentInputConnection ?: return ""
        return ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString()
            ?: (ic.getTextBeforeCursor(3000, 0)?.toString().orEmpty() + ic.getTextAfterCursor(3000, 0)?.toString().orEmpty())
    }

    // ------------------------------------------------------------------ panels

    fun showPanel(id: String) {
        commitComposing()
        val panel = panels[id] ?: return
        // Only tell the old panel it was hidden when switching to a different one (not on a refresh)
        openPanel?.takeIf { it != id }?.let { panels[it]?.onHidden() }
        openPanel = id
        panelHost.removeAllViews()
        panelHost.setBackgroundColor(if (kbTheme.backgroundImage != null) ColorUtils.setAlphaComponent(kbTheme.background, 235) else kbTheme.background)
        // Emoji, GIFs and emoticons get a tall panel over the toolbar, like Gboard
        val media = id in MEDIA_PANELS
        val h = when {
            media -> panelHeight() + dp(47f) + dp(130f)
            id == "clipboard" -> panelHeight() + dp(80f)
            else -> panelHeight()
        }
        strip.visibility = if (media) View.GONE else View.VISIBLE
        panelHost.addView(panel.build(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
        panelHost.visibility = View.VISIBLE
        keyboard.visibility = View.INVISIBLE
        content.minimumHeight = h
        renderStrip()
    }

    fun showGifs(tab: String) {
        (panels["gif"] as? GifPanel)?.open(tab)
        showPanel("gif")
    }

    fun closePanel() {
        openPanel?.let { panels[it]?.onHidden() }
        openPanel = null
        if (!::panelHost.isInitialized) return
        panelHost.removeAllViews()
        panelHost.visibility = View.GONE
        keyboard.visibility = View.VISIBLE
        strip.visibility = View.VISIBLE
        content.minimumHeight = 0
        renderStrip()
    }

    private companion object {
        val MEDIA_PANELS = setOf("emoji", "gif", "emoticons")
    }

    fun backToKeyboard() {
        closePanel()
        currentInputEditorInfo?.let { chooseLayoutFor(it) }
    }

    /** Lets a panel ask for typed text (search, AI prompt) using OmniKey's own keys. */
    fun startInternalInput(hint: String, initial: String = "", onDone: (String) -> Unit) {
        val returnTo = openPanel
        closePanel()
        internal = InternalInput(hint, StringBuilder(initial), returnTo, onDone)
        setLayout(lettersLayout())
        shiftState = ShiftState.OFF; keyboard.shift = shiftState
        renderStrip()
    }

    private fun finishInternal(done: Boolean) {
        val inp = internal ?: return
        internal = null
        inp.returnTo?.let { showPanel(it) } ?: renderStrip()
        if (done) inp.onDone(inp.text.toString().trim())
    }

    // ------------------------------------------------------------------ key handling

    override fun onPress() = feedback()

    override fun onKey(key: Key) {
        typingSeq++
        cursorWord = null
        val inp = internal
        if (inp != null) { onInternalKey(inp, key); return }
        when (key.type) {
            KeyType.CHAR -> if (key.label.isNotEmpty()) typeChar(key.label)
            KeyType.SPACE -> onSpace()
            KeyType.DELETE -> onDelete()
            KeyType.ENTER -> onEnter()
            KeyType.SHIFT -> onShift()
            KeyType.SYMBOLS -> setLayout(Layouts.symbols())
            KeyType.MORE_SYMBOLS -> setLayout(Layouts.moreSymbols())
            KeyType.LETTERS -> { setLayout(lettersLayout()); updateShiftFromContext() }
            KeyType.LANGUAGE -> switchLanguage()
            KeyType.EMOJI -> showPanel("emoji")
            KeyType.NUMPAD -> setLayout(Layouts.numberPad(false))
        }
    }

    override fun onText(text: String) {
        val inp = internal
        val s = if (shiftState != ShiftState.OFF && currentLayout?.isLetters == true) text.uppercase() else text
        if (inp != null) { inp.text.append(s); renderStrip(); return }
        if (s.length == 1 && s[0].isLetter()) typeChar(s) else { commitComposing(autocorrect = true); commit(s) }
        if (shiftState == ShiftState.ON) { shiftState = ShiftState.OFF; keyboard.shift = shiftState }
    }

    private fun onInternalKey(inp: InternalInput, key: Key) {
        when (key.type) {
            KeyType.CHAR -> inp.text.append(if (shiftState != ShiftState.OFF && currentLayout?.isLetters == true) key.label.uppercase() else key.label)
            KeyType.SPACE -> inp.text.append(' ')
            KeyType.DELETE -> if (inp.text.isNotEmpty()) inp.text.deleteCharAt(inp.text.length - 1)
            KeyType.ENTER -> { finishInternal(true); return }
            KeyType.SHIFT -> onShift()
            KeyType.SYMBOLS -> setLayout(Layouts.symbols())
            KeyType.MORE_SYMBOLS -> setLayout(Layouts.moreSymbols())
            KeyType.LETTERS -> setLayout(lettersLayout())
            KeyType.LANGUAGE -> switchLanguage()
            KeyType.EMOJI -> {}
            KeyType.NUMPAD -> setLayout(Layouts.numberPad(false))
        }
        if (key.type == KeyType.CHAR && shiftState == ShiftState.ON) { shiftState = ShiftState.OFF; keyboard.shift = shiftState }
        renderStrip()
    }

    private fun typeChar(label: String) {
        val ic = currentInputConnection ?: return
        val ch = if (shiftState != ShiftState.OFF && currentLayout?.isLetters == true) label.uppercase() else label
        lastAutoCorrect = null
        recentClip = null // like Gboard, the copied-text chip goes away once you type
        recomposedOriginal = null
        // "word ." → "word. " when OmniKey added the space itself
        if (autoSpaceAdded && composing.isEmpty() && ch.length == 1 && ch[0] in ".,!?;:" &&
            ic.getTextBeforeCursor(1, 0)?.toString() == " "
        ) {
            ic.deleteSurroundingText(1, 0)
            commit("$ch ")
            autoSpaceAdded = true
            updateShiftFromContext(); updateSuggestions()
            return
        }
        autoSpaceAdded = false
        val isWordChar = ch.all { it.isLetterOrDigit() || it == '\'' || it == '-' }
        if (swipePendingSpace && isWordChar) {
            commitComposing(); commit(" ")
        }
        swipePendingSpace = false
        if (isWordChar && wantsSuggestions()) {
            composing.append(ch)
            ic.setComposingText(composing, 1)
        } else {
            commitComposing(autocorrect = !isWordChar)
            commit(ch)
        }
        if (shiftState == ShiftState.ON) { shiftState = ShiftState.OFF; keyboard.shift = shiftState }
        if (!isWordChar) updateShiftFromContext()
        if (ch == "." || ch == "!" || ch == "?") saveSentence(currentSentence())
        updateSuggestions()
    }

    private fun onSpace() {
        val ic = currentInputConnection ?: return
        val now = System.currentTimeMillis()
        val hadWord = composing.isNotEmpty()
        swipePendingSpace = false
        // Space right after an automatic space does nothing (no double spaces).
        if (!hadWord && autoSpaceAdded && ic.getTextBeforeCursor(1, 0)?.toString() == " ") {
            autoSpaceAdded = false
            lastSpaceTime = now
            return
        }
        autoSpaceAdded = false
        commitComposing(autocorrect = true)
        // Double space → ". "
        if (!hadWord && prefs.doubleSpacePeriod && now - lastSpaceTime < 450) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            if (before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                ic.deleteSurroundingText(1, 0)
                commit(". ")
                lastSpaceTime = 0
                updateShiftFromContext(); updateSuggestions()
                return
            }
        }
        commit(" ")
        lastSpaceTime = now
        if (hadWord) learnLastPair()
        updateShiftFromContext()
        updateSuggestions()
    }

    private fun onDelete() {
        val ic = currentInputConnection ?: return
        // Like Gboard: backspace right after a swipe removes the whole swiped word
        if (swipePendingSpace && composing.isNotEmpty()) {
            swipePendingSpace = false
            composing.clear()
            ic.commitText("", 1)
            suggestions = emptyList()
            updateShiftFromContext()
            updateSuggestions()
            return
        }
        swipePendingSpace = false
        autoSpaceAdded = false
        // Like Gboard: ⌫ never puts a typo back by itself. It deletes normally, and when you
        // backspace into a word that word becomes editable again with suggestions — after an
        // autocorrect your original spelling is offered there (tap it to undo).
        val undo = lastAutoCorrect
        lastAutoCorrect = null
        if (composing.isNotEmpty()) {
            composing.deleteCharAt(composing.length - 1)
            if (composing.isEmpty()) { ic.commitText("", 1); recomposedOriginal = null } else ic.setComposingText(composing, 1)
        } else {
            val sel = ic.getSelectedText(0)
            if (!sel.isNullOrEmpty()) ic.commitText("", 1)
            else if (Build.VERSION.SDK_INT >= 24) ic.deleteSurroundingTextInCodePoints(1, 0)
            else ic.deleteSurroundingText(1, 0)
            if (sel.isNullOrEmpty()) recomposeBeforeCursor(undo?.takeIf { it.second.isNotEmpty() }?.first)
        }
        if (composing.isEmpty()) updateShiftFromContext()
        updateSuggestions()
    }

    /** Makes the word right before the cursor editable again (composing), like Gboard. */
    private fun recomposeBeforeCursor(original: String?) {
        if (!wantsSuggestions() || internal != null) return
        val ic = currentInputConnection ?: return
        val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
        if (after.isNotEmpty() && after[0].isLetterOrDigit()) return
        val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        val word = Regex("[\\p{L}\\p{N}'-]+$").find(before)?.value ?: return
        if (word.length > 40) return
        val et = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
        if (et.selectionStart != et.selectionEnd) return
        val cursor = et.startOffset + et.selectionStart
        if (cursor - word.length < 0) return
        recomposeTime = android.os.SystemClock.uptimeMillis()
        if (!ic.setComposingRegion(cursor - word.length, cursor)) return
        composing.clear(); composing.append(word)
        recomposedOriginal = original
    }

    private fun onEnter() {
        val ic = currentInputConnection ?: return
        autoSpaceAdded = false
        saveSentence(currentSentence())
        commitComposing(autocorrect = true)
        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        val multiLine = (info?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        if (!noEnterAction && !multiLine && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        updateShiftFromContext()
        updateSuggestions()
    }

    private fun onShift() {
        val now = System.currentTimeMillis()
        shiftState = when (shiftState) {
            ShiftState.OFF -> ShiftState.ON
            ShiftState.ON -> if (now - lastShiftTap < 350) ShiftState.LOCKED else ShiftState.OFF
            ShiftState.LOCKED -> ShiftState.OFF
        }
        lastShiftTap = now
        keyboard.shift = shiftState
    }

    private fun switchLanguage() {
        val langs = prefs.languages
        if (langs.size < 2) return
        commitComposing()
        val next = langs[(langs.indexOf(prefs.currentLanguage) + 1) % langs.size]
        prefs.currentLanguage = next
        settingsDirty = false
        setLayout(lettersLayout())
        updateSuggestions()
    }

    private class Gesture(val points: List<android.graphics.PointF>, val centers: Map<Char, android.graphics.PointF>, val keyWidth: Float)
    private var pendingGesture: Gesture? = null

    override fun onGesture(path: String, points: List<android.graphics.PointF>, centers: Map<Char, android.graphics.PointF>, keyWidth: Float) {
        pendingGesture = Gesture(points, centers, keyWidth)
        onSwipe(path)
    }

    override fun onOneHanded(mode: String) {
        prefs.oneHanded = mode
        keyboard.oneHanded = mode
    }

    /** Slide left from ⌫: delete the word before the cursor (Gboard gesture). */
    override fun onDeleteWords(words: Int) {
        val ic = currentInputConnection ?: return
        if (internal != null) {
            val inp = internal!!
            val trimmed = inp.text.toString().trimEnd()
            val cut = trimmed.lastIndexOf(' ').let { if (it < 0) 0 else it }
            inp.text.setLength(cut); renderStrip(); return
        }
        feedback()
        if (composing.isNotEmpty()) { composing.clear(); ic.commitText("", 1) }
        val before = ic.getTextBeforeCursor(200, 0)?.toString().orEmpty()
        if (before.isEmpty()) return
        var n = 0
        val chars = before.reversed()
        while (n < chars.length && chars[n].isWhitespace()) n++
        while (n < chars.length && !chars[n].isWhitespace()) n++
        ic.deleteSurroundingText(n, 0)
        lastAutoCorrect = null; autoSpaceAdded = false; swipePendingSpace = false
        updateShiftFromContext(); updateSuggestions()
    }

    /** Words that often follow the previous word get a small bonus when decoding a swipe. */
    private fun swipeContext(): Map<String, Double> {
        val model = nextWordModel ?: return emptyMap()
        val before = (currentInputConnection?.getTextBeforeCursor(120, 0)?.toString().orEmpty() +
            (if (swipePendingSpace) " " + composing else "")).trimEnd()
        val prev = if (before.isEmpty() || before.last() in ".!?\n") NextWordModel.START
        else Regex("[\\p{L}']+$").find(before)?.value ?: return emptyMap()
        return model.predict(prev, 8).mapIndexed { i, w -> w to (0.6 - i * 0.06) }.toMap()
    }

    override fun onSwipe(path: String) {
        typingSeq++
        val d = dictionary ?: return
        val inp = internal
        val g = pendingGesture
        pendingGesture = null
        val ctxWords = if (g != null) swipeContext() else emptyMap()
        scope.launch {
            val words = withContext(Dispatchers.Default) {
                (if (g != null) d.decodeGesture(g.points, g.centers, g.keyWidth, context = ctxWords) else emptyList())
                    .ifEmpty { d.decodeSwipe(path) }
            }
            if (words.isEmpty()) return@launch
            val first = applyShiftCase(words.first())
            if (inp != null) {
                if (inp.text.isNotEmpty() && !inp.text.endsWith(" ")) inp.text.append(' ')
                inp.text.append(first)
                renderStrip()
                return@launch
            }
            val ic = currentInputConnection ?: return@launch
            commitComposing()
            if (swipePendingSpace) learnLastPair(extraWord = null)
            val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            if (before.isNotEmpty() && !before[0].isWhitespace() && before[0] !in "([{\"'") commit(" ")
            autoSpaceAdded = false
            composing.clear(); composing.append(first)
            ic.setComposingText(composing, 1)
            swipePendingSpace = true
            if (shiftState == ShiftState.ON) { shiftState = ShiftState.OFF; keyboard.shift = shiftState }
            suggestions = words.map { applyShiftCase(it) }.distinct().take(3).map { StripItem(it, StripItem.Kind.WORD) } +
                (if (prefs.emojiSuggestions) listOfNotNull(EmojiSuggest.forWord(this@OmniKeyService, words.first())?.let { StripItem(it, StripItem.Kind.EMOJI) }) else emptyList())
            renderStrip()
        }
    }

    private fun applyShiftCase(w: String) = when (shiftState) {
        ShiftState.LOCKED -> w.uppercase()
        ShiftState.ON -> w.replaceFirstChar { it.uppercase() }
        ShiftState.OFF -> w
    }

    override fun onCursor(steps: Int) {
        val ic = currentInputConnection ?: return
        autoSpaceAdded = false
        commitComposing()
        val code = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(kotlin.math.abs(steps)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    override fun onSpaceLongPress() {
        // Long-press space: next language (like Gboard), or the system keyboard list with one language.
        if (prefs.languages.size > 1 && internal == null) {
            feedback()
            switchLanguage()
            keyboard.invalidate()
        } else {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
    }

    override fun enterLabel(): String {
        if (internal != null) return "🔍"
        val info = currentInputEditorInfo ?: return "⏎"
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return "⏎"
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> "➜"
            EditorInfo.IME_ACTION_SEARCH -> "🔍"
            EditorInfo.IME_ACTION_SEND -> "➤"
            EditorInfo.IME_ACTION_NEXT -> "⇥"
            EditorInfo.IME_ACTION_DONE -> "✓"
            else -> "⏎"
        }
    }

    override fun spaceLabel(): String {
        val langs = prefs.languages
        if (langs.size < 2) return if (prefs.currentLanguage == "da") "Dansk" else "English"
        val cur = prefs.currentLanguage
        return (listOf(cur) + langs.filter { it != cur }).joinToString(" • ") { it.uppercase() }
    }

    // ------------------------------------------------------------------ text helpers

    /** Suggestions show in every text field except passwords (like Gboard). */
    private fun wantsSuggestions(): Boolean {
        val info = currentInputEditorInfo ?: return true
        if (info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        return !isPasswordField()
    }

    /** Web addresses, emails and "no suggestions" fields are never autocorrected or learned from. */
    private fun isLiteralField(): Boolean {
        val info = currentInputEditorInfo ?: return false
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return variation in setOf(
            InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_FILTER,
        ) || info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
    }

    private fun isPasswordField(): Boolean {
        val info = currentInputEditorInfo ?: return false
        val v = info.inputType and InputType.TYPE_MASK_VARIATION
        return v == InputType.TYPE_TEXT_VARIATION_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || v == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    /** Insert text at the cursor (used by panels too). */
    fun commit(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    fun commitFromPanel(text: String) {
        commitComposing()
        commit(text)
    }

    /** Finish the word being typed, optionally fixing a typo first. */
    fun commitComposing(autocorrect: Boolean = false) {
        if (composing.isEmpty()) return
        val ic = currentInputConnection ?: return
        val typed = composing.toString()
        var final = typed
        if (autocorrect && prefs.autoCorrect && !swipePendingSpace && !isLiteralField()) {
            dictionary?.autoCorrect(typed, prefs.autoCorrectLevel)?.let { fixed ->
                final = fixed
                lastAutoCorrect = typed to fixed
            }
        }
        // After backspacing into a corrected word, don't correct it again
        if (recomposedOriginal != null) { final = typed; lastAutoCorrect = null }
        recomposedOriginal = null
        ic.commitText(final, 1)
        if (prefs.learnWords && final == typed && !isIncognito() && !isLiteralField()) dictionary?.learn(typed)
        composing.clear()
        suggestions = emptyList()
    }

    /** Teaches next-word prediction the last two words before the cursor. */
    private fun learnLastPair(extraWord: String? = null) {
        if (!prefs.learnWords || isIncognito()) return
        val model = nextWordModel ?: return
        val before = (currentInputConnection?.getTextBeforeCursor(120, 0)?.toString().orEmpty() + (extraWord ?: ""))
        val sentence = before.substring(before.indexOfLast { it == '.' || it == '!' || it == '?' || it == '\n' } + 1)
        val words = Regex("[\\p{L}']+").findAll(sentence).map { it.value.lowercase() }.toList()
        when {
            words.size >= 2 -> model.learn(words[words.size - 2], words.last())
            words.size == 1 -> model.learn(NextWordModel.START, words[0])
        }
        if (words.size >= 3) model.learn3(words[words.size - 3], words[words.size - 2], words.last())
        // Remember the sentence so far; it is saved when you finish or send it
        if (words.size >= 3 && prefs.aiLearn && !isLiteralField()) sentenceSnapshot = sentence.trim()
    }

    // ------------------------------------------------------------------ learning your style

    lateinit var styleMemory: com.omnikey.keyboard.text.StyleMemory; private set
    /** The sentence being typed, kept so it can be saved when the app clears the field after sending. */
    private var sentenceSnapshot: String? = null
    private var styleJob: Job? = null

    /** Saves a finished sentence and, every so often, asks your AI to describe how you write. */
    private fun saveSentence(sentence: String?) {
        sentenceSnapshot = null
        if (sentence == null || !prefs.aiLearn || isIncognito() || isLiteralField()) return
        if (!styleMemory.add(sentence)) return
        val since = prefs.sp.getInt(Prefs.K_STYLE_SINCE, 0) + 1
        prefs.sp.edit().putInt(Prefs.K_STYLE_SINCE, since).apply()
        val needFirst = prefs.learnedStyle.isEmpty() && styleMemory.samples().size >= 12
        if ((since >= 25 || needFirst) && prefs.aiUrl.isNotEmpty() && styleJob?.isActive != true) {
            styleJob = scope.launch {
                runCatching { AiClient(prefs).learnStyle(styleMemory.samples()) }.onSuccess { style ->
                    if (style.isNotBlank()) {
                        prefs.sp.edit().putString(Prefs.K_LEARNED_STYLE, style).putInt(Prefs.K_STYLE_SINCE, 0).apply()
                    }
                }
            }
        }
    }

    /** The sentence right before the cursor (from the last . ! ? or new line). */
    private fun currentSentence(): String? {
        val before = currentInputConnection?.getTextBeforeCursor(400, 0)?.toString().orEmpty() + composing
        val end = before.trimEnd()
        val body = end.trimEnd('.', '!', '?')
        val start = body.indexOfLast { it == '.' || it == '!' || it == '?' || it == '\n' } + 1
        return end.substring(start).trim().ifEmpty { null }
    }

    fun isIncognito(): Boolean {
        val info = currentInputEditorInfo ?: return false
        if (isPasswordField()) return true
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return true
        return info.packageName != null && info.packageName in prefs.incognitoApps
    }

    private fun pickItem(item: StripItem) {
        val ic = currentInputConnection ?: return
        feedback()
        when (item.kind) {
            StripItem.Kind.EMOJI -> {
                commitComposing()
                val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
                commit((if (before.isNotEmpty() && !before[0].isWhitespace()) " " else "") + item.text)
                swipePendingSpace = false
                suggestions = emptyList(); renderStrip()
            }
            StripItem.Kind.AI -> {
                val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
                val needsSpace = before.isNotEmpty() && !before[0].isWhitespace() &&
                    item.text.firstOrNull()?.let { it.isLetterOrDigit() } == true
                commit((if (needsSpace) " " else "") + item.text)
                suggestions = emptyList(); renderStrip()
            }
            StripItem.Kind.SHORTCUT -> pickSuggestion(item.text, learn = false)
            StripItem.Kind.TYPED -> if (cursorWord != null) {
                // Keep the word as it is
                cursorWord = null; suggestions = emptyList(); renderStrip()
            } else pickSuggestion(item.text, learn = true)
            StripItem.Kind.REPLACE -> {
                // Replace the whole word around the cursor
                val cw = cursorWord ?: return
                ic.beginBatchEdit()
                ic.deleteSurroundingText(cw.second, cw.third)
                ic.commitText(item.text, 1)
                ic.endBatchEdit()
                if (prefs.learnWords && !isIncognito()) dictionary?.learn(item.text)
                cursorWord = null
                suggestions = emptyList(); renderStrip()
            }
            else -> pickSuggestion(item.text, learn = true)
        }
    }

    private fun pickSuggestion(word: String, learn: Boolean) {
        val ic = currentInputConnection ?: return
        recomposedOriginal = null
        if (composing.isNotEmpty()) {
            ic.setComposingText(word, 1)
            ic.finishComposingText()
            composing.clear()
        } else {
            ic.commitText(word, 1)
        }
        if (learn && prefs.learnWords && !isIncognito() && !word.contains(' ')) dictionary?.learn(word)
        commit(" ")
        if (learn) learnLastPair()
        autoSpaceAdded = true
        swipePendingSpace = false
        lastAutoCorrect = null
        suggestions = emptyList()
        updateShiftFromContext()
        updateSuggestions()
    }

    private fun updateSuggestions() {
        suggestJob?.cancel()
        if (liveTranslate != null) scheduleLiveTranslate()
        val d = dictionary
        if (openPanel != null || internal != null || !wantsSuggestions()) {
            if (!swipePendingSpace) suggestions = emptyList()
            renderStrip(); return
        }
        if (swipePendingSpace) { renderStrip(); return }
        if (composing.isEmpty()) { showPredictions(); return }
        if (d == null || !d.loaded) { suggestions = emptyList(); renderStrip(); return }
        val typed = composing.toString()
        suggestJob = scope.launch {
            delay(25)
            val acOn = prefs.autoCorrect && !isLiteralField()
            val (words, fix) = withContext(Dispatchers.Default) {
                d.suggest(typed, 3).map { it.word } to (if (acOn) d.autoCorrect(typed, prefs.autoCorrectLevel) else null)
            }
            val list = mutableListOf<StripItem>()
            if (prefs.shortcutsOn) shortcuts.expansionFor(typed)?.let { list += StripItem(it, StripItem.Kind.SHORTCUT) }
            val original = recomposedOriginal
            when {
                // Backspaced into an autocorrected word: offer what you originally typed (tap = undo)
                original != null && !original.equals(typed, ignoreCase = false) -> {
                    list += StripItem(original, StripItem.Kind.TYPED)
                    list += StripItem(typed, StripItem.Kind.WORD)
                }
                // Space will fix this word: show your spelling on the left, the fix bold in the middle
                fix != null -> {
                    list += StripItem(typed, StripItem.Kind.TYPED)
                    list += StripItem(fix, StripItem.Kind.WORD)
                }
                !d.contains(typed) -> list += StripItem(typed, StripItem.Kind.TYPED)
            }
            words.forEach { w -> if (list.none { it.text.equals(w, ignoreCase = true) }) list += StripItem(w, StripItem.Kind.WORD) }
            val trimmed = list.take(3).toMutableList()
            if (prefs.emojiSuggestions) {
                EmojiSuggest.forWord(this@OmniKeyService, typed)?.let {
                    trimmed += StripItem(com.omnikey.keyboard.panels.SkinTones.withSaved(this@OmniKeyService, it), StripItem.Kind.EMOJI)
                }
            }
            suggestions = trimmed
            renderStrip()
        }
    }

    /** After a space: guess the next word. */
    private fun showPredictions() {
        val model = nextWordModel
        if (!prefs.nextWord || model == null) { suggestions = emptyList(); renderStrip(); return }
        val before = currentInputConnection?.getTextBeforeCursor(120, 0)?.toString().orEmpty()
        val prev: String? = when {
            before.isBlank() -> NextWordModel.START
            !before.last().isWhitespace() -> null
            else -> {
                val trimmed = before.trimEnd()
                if (trimmed.last() in ".!?\n") NextWordModel.START
                else Regex("[\\p{L}']+$").find(trimmed)?.value
            }
        }
        if (prev == null) { suggestions = emptyList(); renderStrip(); return }
        val cap = shiftState != ShiftState.OFF
        val prev2 = if (prev == NextWordModel.START) null else
            Regex("([\\p{L}']+)[^\\p{L}']+[\\p{L}']+\\s*$").find(before)?.groupValues?.get(1)
        suggestions = model.predict(prev, 3, prev2).map {
            StripItem(if (cap) it.replaceFirstChar { c -> c.uppercase() } else it, StripItem.Kind.PREDICTION)
        }
        renderStrip()
        scheduleSmartCompose(before)
    }

    // ------------------------------------------------------------------ Smart Compose

    private var composeJob: Job? = null
    private var typingSeq = 0

    /**
     * Gboard's Smart Compose: when you pause after a word, your AI suggests how the
     * sentence goes on. It shows as ✨ in the strip; tap it to add the words.
     */
    private fun scheduleSmartCompose(before: String) {
        composeJob?.cancel()
        if (!prefs.smartCompose || !aiStripAvailable() || isLiteralField() || internal != null || openPanel != null) return
        if (before.isEmpty() || !before.last().isWhitespace()) return
        val sentence = before.substring(before.indexOfLast { it == '.' || it == '!' || it == '?' || it == '\n' } + 1)
        if (Regex("[\\p{L}']+").findAll(sentence).count() < 2) return
        val seq = typingSeq
        composeJob = scope.launch {
            delay(1100)
            if (seq != typingSeq) return@launch
            val ic = currentInputConnection ?: return@launch
            val text = ic.getTextBeforeCursor(1200, 0)?.toString().orEmpty()
            val r = try { AiClient(prefs).continueText(text, if (prefs.aiLearn) styleMemory.recent(6) else emptyList()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { "" }
            val words = r.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(8).joinToString(" ")
            if (words.isNotEmpty() && seq == typingSeq && composing.isEmpty() && openPanel == null) {
                suggestions = listOf(StripItem(words, StripItem.Kind.AI)) + suggestions.filter { it.kind == StripItem.Kind.PREDICTION }.take(1)
                renderStrip()
            }
        }
    }

    private fun updateShiftFromContext() {
        if (!::keyboard.isInitialized || shiftState == ShiftState.LOCKED) return
        val ic = currentInputConnection
        val info = currentInputEditorInfo
        val auto = prefs.autoCapitalize && ic != null && info != null && composing.isEmpty() &&
            currentLayout?.isLetters == true && ic.getCursorCapsMode(info.inputType) != 0
        shiftState = if (auto) ShiftState.ON else ShiftState.OFF
        keyboard.shift = shiftState
    }

    /** All text in the field, or just the selection when something is selected. */
    fun readFieldText(): Pair<String, Boolean> {
        commitComposing()
        val ic = currentInputConnection ?: return "" to false
        val sel = ic.getSelectedText(0)?.toString()
        if (!sel.isNullOrEmpty()) return sel to true
        val et = ic.getExtractedText(ExtractedTextRequest(), 0)
        val all = et?.text?.toString()
            ?: (ic.getTextBeforeCursor(5000, 0)?.toString().orEmpty() + ic.getTextAfterCursor(5000, 0)?.toString().orEmpty())
        return all to false
    }

    /** Replaces the selection, or the whole field when nothing is selected. */
    fun replaceFieldText(newText: String, selectionOnly: Boolean) {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        if (!selectionOnly) {
            val before = ic.getTextBeforeCursor(100_000, 0)?.length ?: 0
            val after = ic.getTextAfterCursor(100_000, 0)?.length ?: 0
            ic.deleteSurroundingText(before, after)
        }
        ic.commitText(newText, 1)
        ic.endBatchEdit()
    }

    fun sendKey(code: Int, meta: Int = 0) {
        val ic = currentInputConnection ?: return
        commitComposing()
        val now = android.os.SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
    }

    fun contextAction(id: Int) {
        commitComposing()
        currentInputConnection?.performContextMenuAction(id)
    }

    // ------------------------------------------------------------------ clipboard

    private fun recentClipFresh() =
        recentClip != null && System.currentTimeMillis() - recentClipTime < 90_000

    /** Something was just copied: save it to history and offer it as a chip. */
    private fun onClipChanged() {
        captureClipboard()
        if (isIncognito()) return
        runCatching {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return
            if (Build.VERSION.SDK_INT >= 33 && clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
            val text = clip.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
            if (text.isEmpty()) return
            recentClip = text
            recentClipTime = System.currentTimeMillis()
            if (::strip.isInitialized && composing.isEmpty()) renderStrip()
        }
    }

    private fun captureClipboard() {
        if (!prefs.clipboardHistory || isIncognito()) return
        runCatching {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return
            val desc = clip.description
            // Respect apps (password managers) that mark copies as sensitive.
            if (Build.VERSION.SDK_INT >= 33 && desc.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
            val text = clip.getItemAt(0)?.coerceToText(this)?.toString() ?: return
            clipStore.add(text, prefs.clipboardMax)
        }
    }

    fun copyToClipboard(text: String) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("OmniKey", text))
    }

    // ------------------------------------------------------------------ feedback

    fun feedback() {
        if (prefs.vibrate) {
            runCatching {
                val v = if (Build.VERSION.SDK_INT >= 31)
                    (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                else @Suppress("DEPRECATION") (getSystemService(VIBRATOR_SERVICE) as Vibrator)
                v.vibrate(VibrationEffect.createOneShot(prefs.vibrateMs.toLong().coerceAtLeast(1), VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
        if (prefs.keySound) {
            (getSystemService(AUDIO_SERVICE) as AudioManager).playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, -1f)
        }
    }

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    fun dp(v: Float) = Ui.dp(this, v)
}
