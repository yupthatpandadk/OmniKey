package com.omnikey.keyboard.panels

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.omnikey.keyboard.OmniKeyService
import com.omnikey.keyboard.settings.MainActivity
import com.omnikey.keyboard.ui.IconView
import com.omnikey.keyboard.ui.Icons

/**
 * 🎤 Voice typing like Gboard: speak and the words appear in your message.
 * Uses the phone's speech recognition (Google on most phones).
 */
class VoicePanel(host: OmniKeyService) : Panel(host) {

    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var partial = ""
    private var status = ""
    private var level = 0f
    private var micView: IconView? = null

    override fun build(): View {
        val root = Ui.column(ctx).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val hasMic = ContextCompat.checkSelfPermission(host, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        val text = when {
            !hasMic -> "OmniKey needs microphone access for voice typing."
            !SpeechRecognizer.isRecognitionAvailable(host) -> "Voice typing isn't available on this phone. Install or update the Google app."
            partial.isNotEmpty() -> partial
            listening -> if (status.isNotEmpty()) status else "Speak now…"
            status.isNotEmpty() -> status
            else -> "Tap the microphone and speak"
        }
        root.addView(Ui.label(ctx, t, text, 18f, if (partial.isNotEmpty()) t.text else t.hint).apply {
            gravity = Gravity.CENTER
            maxLines = 3
            setPadding(dp(20f), dp(16f), dp(20f), dp(8f))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Big round mic like Gboard; the ring grows with your voice
        val micBox = FrameLayout(ctx)
        val ringSize = dp(96f)
        val ring = View(ctx).apply {
            background = Ui.rounded(ColorUtils.setAlphaComponent(t.accent, 60), ringSize / 2f)
            val s = if (listening) 0.85f + level * 0.35f else 0.85f
            scaleX = s; scaleY = s
        }
        micBox.addView(ring, FrameLayout.LayoutParams(ringSize, ringSize, Gravity.CENTER))
        micView = IconView(ctx, Icons.MIC, if (listening) t.onAccent else t.text, if (listening) t.accent else t.specialKey, 30f).apply {
            setOnClickListener {
                host.feedback()
                when {
                    !hasMic -> askPermission()
                    listening -> stop()
                    else -> start()
                }
            }
        }
        micBox.addView(micView, FrameLayout.LayoutParams(dp(72f), dp(72f), Gravity.CENTER))
        root.addView(micBox, LinearLayout.LayoutParams(ringSize, ringSize))
        root.addView(Ui.label(ctx, t, if (listening) "Tap to stop" else "Tap to speak", 12f, t.hint).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(4f), 0, dp(6f))
        })
        root.addView(bottomBar("␣" to { host.commitFromPanel(" ") }))
        if (hasMic && !listening && partial.isEmpty() && status.isEmpty()) root.post { start() }
        return root
    }

    override fun onHidden() {
        stop()
        recognizer?.destroy(); recognizer = null
        partial = ""; status = ""
    }

    private fun askPermission() {
        host.startActivity(Intent(host, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_ASK_MIC, true))
    }

    private fun language() = if (host.prefs.currentLanguage == "da") "da-DK" else "en-US"

    private fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(host)) { refresh(); return }
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(host).also { recognizer = it }
        r.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        partial = ""; status = ""
        listening = true
        runCatching { r.startListening(intent) }.onFailure { listening = false; status = "Couldn't start voice typing" }
        refresh()
    }

    private fun stop() {
        if (!listening) return
        listening = false
        runCatching { recognizer?.stopListening() }
    }

    private fun refresh() {
        if (host.currentPanel == "voice") host.showPanel("voice")
    }

    private fun commit(text: String) {
        if (text.isBlank()) return
        val before = host.currentInputConnection?.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val sep = if (before.isNotEmpty() && !before[0].isWhitespace()) " " else ""
        // Capital letter at the start of a sentence
        val b2 = host.currentInputConnection?.getTextBeforeCursor(3, 0)?.toString().orEmpty().trimEnd()
        val cap = b2.isEmpty() || b2.last() in ".!?\n"
        host.commitFromPanel(sep + if (cap) text.replaceFirstChar { it.uppercase() } else text)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { status = "Speak now…"; refresh() }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {
            level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            micView?.let { (it.parent as? ViewGroup)?.getChildAt(0)?.apply {
                val s = 0.85f + level * 0.35f; scaleX = s; scaleY = s
            } }
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { status = "Thinking…" }
        override fun onError(error: Int) {
            listening = false
            status = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Tap the mic to try again."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "No connection for voice typing."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed."
                else -> "Voice typing stopped (error $error). Tap the mic to try again."
            }
            partial = ""
            refresh()
        }
        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            listening = false
            partial = ""
            commit(text)
            status = if (text.isBlank()) "Didn't catch that. Tap the mic to try again." else "Tap the mic to keep talking"
            refresh()
        }
        override fun onPartialResults(partialResults: Bundle?) {
            partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            refresh()
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
