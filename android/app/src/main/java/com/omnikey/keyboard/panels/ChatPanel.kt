package com.omnikey.keyboard.panels

import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.omnikey.keyboard.OmniKeyService
import com.omnikey.keyboard.ai.AiClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 💬 Ask your AI anything from inside the keyboard. Tap an answer to put it in your message. */
class ChatPanel(host: OmniKeyService) : Panel(host) {

    private val history = mutableListOf<Pair<String, String>>() // role to text
    private var busy = false
    private var job: Job? = null

    override fun build(): View {
        val root = Ui.column(ctx)
        val client = AiClient(host.prefs)

        val list = Ui.column(ctx).apply { setPadding(dp(8f), dp(6f), dp(8f), dp(6f)) }
        val scroll = ScrollView(ctx).apply { addView(list) }

        if (!client.isConfigured) {
            list.addView(hint("Connect your AI first: OmniKey settings → AI & translate → server address and model."))
        } else if (history.isEmpty() && !busy) {
            list.addView(hint("Ask anything — a fact, an idea, a message to write. Tap an answer to insert it, long-press to copy."))
        }
        history.forEach { (role, text) -> list.addView(bubble(role == "user", text)) }
        if (busy) list.addView(hint("Thinking…"))

        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }

        root.addView(bottomBar(
            "✍️ Ask…" to { ask() },
            "🧹 New chat" to { job?.cancel(); busy = false; history.clear(); host.showPanel("chat") },
            withDelete = false
        ))
        return root
    }

    private fun ask() {
        host.startInternalInput("Ask your AI…") { q ->
            if (q.isBlank()) return@startInternalInput
            history += "user" to q
            busy = true
            host.showPanel("chat")
            job?.cancel()
            job = host.scope.launch {
                val answer = try {
                    AiClient(host.prefs).chat(history.toList())
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "⚠️ ${e.message}"
                }
                history += "assistant" to answer
                busy = false
                if (host.currentPanel == "chat") host.showPanel("chat")
            }
        }
    }

    private fun hint(text: String) = Ui.label(ctx, t, text, 13f, t.hint).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
    }

    private fun bubble(mine: Boolean, text: String): View {
        val tv = TextView(ctx).apply {
            this.text = text
            setTextColor(if (mine) t.onAccent else t.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            background = Ui.rounded(if (mine) t.accent else ColorUtils.blendARGB(t.key, t.accent, 0.08f), dp(14f).toFloat())
            maxWidth = (host.resources.displayMetrics.widthPixels * 0.8f).toInt()
            if (!mine) {
                setOnClickListener { host.feedback(); host.commitFromPanel(text); host.backToKeyboard() }
                setOnLongClickListener { host.copyToClipboard(text); host.toast("Copied"); true }
            }
        }
        return FrameLayout(ctx).apply {
            setPadding(0, dp(3f), 0, dp(3f))
            addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                if (mine) Gravity.END else Gravity.START))
        }
    }
}
