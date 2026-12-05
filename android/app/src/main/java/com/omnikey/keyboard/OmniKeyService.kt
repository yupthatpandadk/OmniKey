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
import com.omnikey.keyboard.text.Dictionary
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

class OmniKeyService : android.inputmethodservice.InputMethodService(), KeyboardView.Listener {

    lateinit var prefs: Prefs; private set
    lateinit var clipStore: ClipboardStore; private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var kbTheme: KeyboardTheme = Themes.presets.first(); private set

    private lateinit var root: LinearLayout
    private lateinit var strip: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var panelHost: FrameLayout
    private lateinit var keyboard: KeyboardView

    private val dictionaries = HashMap<String, Dictionary>()
    private val dictionary: Dictionary? get() = dictionaries[prefs.currentLanguage]

    // Panels
    private val panels by lazy {
        mapOf(
            "emoji" to EmojiPanel(this), "gif" to GifPanel(this), "clipboard" to ClipboardPanel(this),
            "tools" to ToolsPanel(this), "ai" to AiPanel(this, translate = false), "translate" to AiPanel(this, translate = true),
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
    private var suggestions: List<String> = emptyList()
    private var suggestJob: Job? = null
    private var currentLayout: KeyboardLayout? = null
    private var settingsDirty = true

    // Internal text field (emoji / GIF search, AI prompt) typed with our own keys
    private class InternalInput(val hint: String, val text: StringBuilder, val returnTo: String?, val onDone: (String) -> Unit)
    private var internal: InternalInput? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> settingsDirty = true }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        clipStore = ClipboardStore(this)
        prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).addPrimaryClipChangedListener(clipListener)
        loadDictionaries()
    }

    override fun onDestroy() {
        prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener)
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).removePrimaryClipChangedListener(clipListener)
        dictionaries.values.forEach { it.save() }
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
        }
    }

    override fun onCreateInputView(): View {
        root = Ui.column(this)
        strip = Ui.row(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46f))
            setPadding(dp(4f), 0, dp(4f), 0)
        }
        keyboard = KeyboardView(this, this)
        panelHost = FrameLayout(this).apply { visibility = View.GONE }
        content = FrameLayout(this).apply {
            addView(keyboard, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(panelHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        root.addView(strip)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        settingsDirty = true
        applySettings()
        return root
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (settingsDirty) applySettings()
        composing.clear()
        swipePendingSpace = false
        lastAutoCorrect = null
        internal = null
        closePanel()
        captureClipboard()
        chooseLayoutFor(info)
        updateShiftFromContext()
        updateSuggestions()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        if (composing.isNotEmpty()) currentInputConnection?.finishComposingText()
        composing.clear()
        dictionaries.values.forEach { it.save() }
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // The user tapped somewhere else in the text: drop our composing word.
        if (composing.isNotEmpty() && (candidatesStart == -1 || newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            composing.clear()
            currentInputConnection?.finishComposingText()
            swipePendingSpace = false
            updateSuggestions()
        }
        if (composing.isEmpty()) updateShiftFromContext()
    }

    // ------------------------------------------------------------------ settings & look

    private fun applySettings() {
        if (!::root.isInitialized) return
        settingsDirty = false
        loadDictionaries()
        kbTheme = Themes.current(this)
        val t = kbTheme
        root.setBackgroundColor(t.background)
        strip.setBackgroundColor(t.stripBackground)
        keyboard.theme = t
        keyboard.swipeEnabled = prefs.swipeTyping
        keyboard.showHints = prefs.showKeyHints
        keyboard.keyBorders = prefs.keyBorders
        keyboard.keyHeightPx = (dp(54f) * prefs.keyHeightPercent / 100f).toInt()
        keyboard.oneHanded = prefs.oneHanded
        runCatching { window?.window?.navigationBarColor = t.background }
        currentInputEditorInfo?.let { chooseLayoutFor(it) } ?: setLayout(lettersLayout())
        renderStrip()
    }

    fun refreshLook() { settingsDirty = true; applySettings() }

    private fun lettersLayout() = Layouts.letters(prefs.currentLanguage, prefs.numberRow, prefs.languages.size > 1)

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
            openPanel == null && suggestions.isNotEmpty() -> {
                strip.addView(stripButton("⋯") { suggestions = emptyList(); renderStrip() })
                suggestions.forEachIndexed { i, s ->
                    if (i > 0) strip.addView(View(this).apply { setBackgroundColor(ColorUtils.setAlphaComponent(t.hint, 80)) },
                        LinearLayout.LayoutParams(dp(1f), dp(22f)))
                    val tv = TextView(this).apply {
                        text = s
                        setTextColor(if (i == 0) t.text else t.text)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (i == 0) 17f else 16f)
                        if (i == 0) setTypeface(typeface, android.graphics.Typeface.BOLD)
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        background = Ui.ripple(Ui.rounded(0, dp(8f).toFloat()), t)
                        setOnClickListener { pickSuggestion(s) }
                        setOnLongClickListener { offerForget(s); true }
                    }
                    strip.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
                }
            }
            else -> {
                val tools = listOf(
                    "emoji" to "😊", "gif" to "GIF", "clipboard" to "📋", "ai" to "✨",
                    "translate" to "🌐", "tools" to "🛠", "settings" to "⚙️"
                )
                tools.forEach { (id, icon) ->
                    val selected = openPanel == id
                    val tv = TextView(this).apply {
                        text = icon
                        setTextColor(if (selected) t.onAccent else t.text)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (icon.length > 2) 13f else 19f)
                        if (icon == "GIF") setTypeface(typeface, android.graphics.Typeface.BOLD)
                        gravity = Gravity.CENTER
                        background = Ui.ripple(Ui.rounded(if (selected) t.accent else 0, dp(10f).toFloat()), t)
                        setOnClickListener { feedback(); onToolTapped(id) }
                    }
                    strip.addView(tv, LinearLayout.LayoutParams(0, dp(38f), 1f).apply { marginStart = dp(2f); marginEnd = dp(2f) })
                }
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

    // ------------------------------------------------------------------ panels

    fun showPanel(id: String) {
        commitComposing()
        val panel = panels[id] ?: return
        openPanel?.let { panels[it]?.onHidden() }
        openPanel = id
        panelHost.removeAllViews()
        panelHost.setBackgroundColor(if (kbTheme.backgroundImage != null) ColorUtils.setAlphaComponent(kbTheme.background, 235) else kbTheme.background)
        panelHost.addView(panel.build(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelHeight()))
        panelHost.visibility = View.VISIBLE
        keyboard.visibility = View.INVISIBLE
        // Keep the area the same height as the keyboard
        content.minimumHeight = panelHeight()
        renderStrip()
    }

    fun closePanel() {
        openPanel?.let { panels[it]?.onHidden() }
        openPanel = null
        if (!::panelHost.isInitialized) return
        panelHost.removeAllViews()
        panelHost.visibility = View.GONE
        keyboard.visibility = View.VISIBLE
        renderStrip()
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
        }
        if (key.type == KeyType.CHAR && shiftState == ShiftState.ON) { shiftState = ShiftState.OFF; keyboard.shift = shiftState }
        renderStrip()
    }

    private fun typeChar(label: String) {
        val ic = currentInputConnection ?: return
        val ch = if (shiftState != ShiftState.OFF && currentLayout?.isLetters == true) label.uppercase() else label
        lastAutoCorrect = null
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
        updateSuggestions()
    }

    private fun onSpace() {
        val ic = currentInputConnection ?: return
        val now = System.currentTimeMillis()
        val hadWord = composing.isNotEmpty()
        swipePendingSpace = false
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
        updateShiftFromContext()
        updateSuggestions()
    }

    private fun onDelete() {
        val ic = currentInputConnection ?: return
        swipePendingSpace = false
        val undo = lastAutoCorrect
        if (undo != null && composing.isEmpty()) {
            // Backspace right after an autocorrect puts back what you typed.
            lastAutoCorrect = null
            val before = ic.getTextBeforeCursor(undo.second.length + 1, 0)?.toString().orEmpty()
            if (before == undo.second + " " || before == undo.second) {
                ic.deleteSurroundingText(before.length, 0)
                commit(undo.first)
                dictionary?.learn(undo.first)
                updateSuggestions()
                return
            }
        }
        lastAutoCorrect = null
        if (composing.isNotEmpty()) {
            composing.deleteCharAt(composing.length - 1)
            if (composing.isEmpty()) ic.commitText("", 1) else ic.setComposingText(composing, 1)
        } else {
            val sel = ic.getSelectedText(0)
            if (!sel.isNullOrEmpty()) ic.commitText("", 1)
            else if (Build.VERSION.SDK_INT >= 24) ic.deleteSurroundingTextInCodePoints(1, 0)
            else ic.deleteSurroundingText(1, 0)
        }
        if (composing.isEmpty()) updateShiftFromContext()
        updateSuggestions()
    }

    private fun onEnter() {
        val ic = currentInputConnection ?: return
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

    override fun onSwipe(path: String) {
        val d = dictionary ?: return
        val inp = internal
        scope.launch {
            val words = withContext(Dispatchers.Default) { d.decodeSwipe(path) }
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
            val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            if (before.isNotEmpty() && !before[0].isWhitespace() && before[0] !in "([{\"'") commit(" ")
            composing.clear(); composing.append(first)
            ic.setComposingText(composing, 1)
            swipePendingSpace = true
            if (shiftState == ShiftState.ON) { shiftState = ShiftState.OFF; keyboard.shift = shiftState }
            suggestions = words.map { applyShiftCase(it) }.distinct().take(3)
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
        commitComposing()
        val code = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(kotlin.math.abs(steps)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    override fun onSpaceLongPress() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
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

    override fun spaceLabel(): String = when (prefs.currentLanguage) {
        "da" -> "Dansk"
        else -> "English"
    }

    // ------------------------------------------------------------------ text helpers

    private fun wantsSuggestions(): Boolean {
        val info = currentInputEditorInfo ?: return true
        if (info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return variation !in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
        ) && info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0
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
        if (autocorrect && prefs.autoCorrect && !swipePendingSpace) {
            dictionary?.autoCorrect(typed)?.let { fixed ->
                final = fixed
                lastAutoCorrect = typed to fixed
            }
        }
        ic.commitText(final, 1)
        if (prefs.learnWords && final == typed && !isPasswordField()) dictionary?.learn(typed)
        composing.clear()
        suggestions = emptyList()
    }

    private fun pickSuggestion(word: String) {
        val ic = currentInputConnection ?: return
        feedback()
        if (composing.isNotEmpty()) {
            ic.setComposingText(word, 1)
            ic.finishComposingText()
            composing.clear()
        } else {
            ic.commitText(word, 1)
        }
        if (prefs.learnWords) dictionary?.learn(word)
        commit(" ")
        swipePendingSpace = false
        lastAutoCorrect = null
        suggestions = emptyList()
        updateShiftFromContext()
        renderStrip()
    }

    private fun updateSuggestions() {
        suggestJob?.cancel()
        val d = dictionary
        if (composing.isEmpty() || d == null || !d.loaded || openPanel != null) {
            if (!swipePendingSpace) suggestions = emptyList()
            renderStrip()
            return
        }
        val typed = composing.toString()
        suggestJob = scope.launch {
            delay(25)
            val list = withContext(Dispatchers.Default) { d.suggest(typed, 3) }.map { it.word }.toMutableList()
            // Always offer exactly what was typed first when it is not a known word.
            if (!d.contains(typed)) list.add(0, typed)
            suggestions = list.distinct().take(3)
            renderStrip()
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

    private fun captureClipboard() {
        if (!prefs.clipboardHistory) return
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
