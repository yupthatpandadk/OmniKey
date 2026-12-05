package com.omnikey.keyboard.panels

import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.omnikey.keyboard.OmniKeyService
import com.omnikey.keyboard.ai.AiClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * ✨ AI writing tools and 🌐 translate. Works on the selected text, or the whole
 * field when nothing is selected. Results are previewed before they replace anything.
 */
class AiPanel(host: OmniKeyService, private val translate: Boolean) : Panel(host) {

    private val client by lazy { AiClient(host.prefs) }
    private var job: Job? = null
    private var result: String? = null
    private var error: String? = null
    private var running = false
    private var selectionOnly = false

    companion object {
        val LANGUAGES = listOf(
            "English", "Danish", "German", "Swedish", "Norwegian", "Spanish", "French", "Italian",
            "Dutch", "Polish", "Portuguese", "Ukrainian", "Turkish", "Arabic", "Chinese", "Japanese", "Korean"
        )
    }

    override fun build(): View {
        val root = Ui.column(ctx)
        val chips = Ui.row(ctx).apply { setPadding(dp(6f), dp(4f), dp(6f), dp(4f)) }

        if (translate) {
            val target = host.prefs.translateTarget
            chips.addView(Ui.chip(ctx, t, "⚡ Live: $target") {
                host.feedback()
                if (!client.isConfigured) host.toast("Connect your AI in OmniKey settings first")
                else host.startLiveTranslate(target)
            })
            LANGUAGES.forEach { lang ->
                chips.addView(Ui.chip(ctx, t, lang, selected = lang == target) {
                    host.prefs.setTranslateTarget(lang)
                    start { text -> client.translate(text, lang) }
                })
            }
        } else {
            AiClient.Action.entries.forEach { action ->
                chips.addView(Ui.chip(ctx, t, action.label) { start { text -> client.run(action, text) } })
            }
            // Your own saved prompts (long-press to delete)
            host.prompts.all().forEach { (name, instruction) ->
                chips.addView(Ui.chip(ctx, t, "⭐ $name") { start { text -> client.custom(instruction, text) } }.apply {
                    setOnLongClickListener {
                        host.prompts.remove(name); host.toast("Removed “$name”"); host.showPanel("ai"); true
                    }
                })
            }
            chips.addView(Ui.chip(ctx, t, "＋ Save prompt") {
                host.startInternalInput("Instruction to save, e.g. make it sound like a pirate") { instruction ->
                    if (instruction.isNotBlank()) {
                        val name = instruction.take(22).trim() + if (instruction.length > 22) "…" else ""
                        host.prompts.put(name, instruction)
                        host.toast("Saved ⭐ $name")
                    }
                }
            })
            chips.addView(Ui.chip(ctx, t, "💡 Ask AI…") {
                host.startInternalInput("Tell the AI what to write or change") { prompt ->
                    if (prompt.isNotBlank()) start(allowEmpty = true) { text -> client.custom(prompt, text) }
                }
            }, 0)
        }
        root.addView(Ui.hScroll(ctx, chips))

        // Preview area
        val preview = TextView(ctx).apply {
            setTextColor(t.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            setTextIsSelectable(false)
        }
        val box = ScrollView(ctx).apply {
            background = Ui.rounded(t.key, dp(12f).toFloat())
            addView(preview)
        }
        val holder = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8f), dp(2f), dp(8f), dp(4f))
            addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        when {
            !client.isConfigured -> {
                preview.text = "Connect your AI first:\nOmniKey settings → AI → server address (for example your Ollama server http://your-server:11434) and model name."
                preview.setTextColor(t.hint)
            }
            running -> {
                preview.text = if (translate) "Translating…" else "Thinking…"
                preview.setTextColor(t.hint)
                holder.addView(ProgressBar(ctx).apply { isIndeterminate = true }, LinearLayout.LayoutParams(dp(28f), dp(28f)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            }
            error != null -> { preview.text = "⚠️ $error"; preview.setTextColor(t.hint) }
            result != null -> preview.text = result
            else -> {
                preview.text = if (translate)
                    "Pick a language to translate ${whatText()}.\nTranslating into: ${host.prefs.translateTarget}"
                else "Pick an action to use on ${whatText()}, or tap 💡 Ask AI to have it write something new."
                preview.setTextColor(t.hint)
            }
        }
        root.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val r = result
        root.addView(
            if (r != null && !running) bottomBar(
                "✓ Replace" to { host.replaceFieldText(r, selectionOnly); clear(); host.backToKeyboard() },
                "＋ Insert" to { host.commitFromPanel(if (needsSpaceBefore()) " $r" else r); clear(); host.backToKeyboard() },
                "⧉ Copy" to { host.copyToClipboard(r); host.toast("Copied") },
                withDelete = false
            ) else bottomBar(withDelete = false)
        )
        return root
    }

    private fun whatText(): String {
        val (text, selected) = host.readFieldText()
        return when {
            selected -> "the selected text"
            text.isBlank() -> "your text (the field is empty)"
            else -> "everything in the text field"
        }
    }

    private fun needsSpaceBefore(): Boolean {
        val before = host.currentInputConnection?.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        return before.isNotEmpty() && !before[0].isWhitespace()
    }

    private fun start(allowEmpty: Boolean = false, call: suspend (String) -> String) {
        host.feedback()
        if (!client.isConfigured) { host.showPanel(if (translate) "translate" else "ai"); return }
        val (text, selected) = host.readFieldText()
        if (text.isBlank() && !allowEmpty) {
            error = "Type or select some text first."; result = null
            host.showPanel(if (translate) "translate" else "ai"); return
        }
        selectionOnly = selected
        job?.cancel()
        running = true; error = null; result = null
        host.showPanel(if (translate) "translate" else "ai")
        job = host.scope.launch {
            try {
                result = call(text).ifBlank { null }
                if (result == null) error = "The AI sent back an empty answer."
            } catch (e: AiClient.AiException) {
                error = e.message
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Something went wrong: ${e.message}"
            } finally {
                running = false
            }
            val id = if (translate) "translate" else "ai"
            if (host.currentPanel == id) host.showPanel(id)
        }
    }

    private fun clear() { result = null; error = null }

}
