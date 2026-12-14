package com.omnikey.keyboard.ai

import com.omnikey.keyboard.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Talks to your own Ollama server (default) or any OpenAI-compatible API.
 * Nothing is sent anywhere unless you set a server address in OmniKey settings.
 */
class AiClient(private val prefs: Prefs) {

    class AiException(message: String) : Exception(message)

    enum class Action(val label: String, val instruction: String) {
        FIX("✅ Fix grammar", "Fix spelling, grammar and punctuation. Keep the same language, meaning and tone."),
        REWRITE("✍️ Rewrite", "Rewrite the text so it reads clearly and naturally. Keep the same language and meaning."),
        FORMAL("🎩 Formal", "Rewrite the text in a polite, professional tone. Keep the same language."),
        CASUAL("😎 Casual", "Rewrite the text in a relaxed, friendly tone. Keep the same language."),
        SHORTER("✂️ Shorter", "Make the text shorter and more to the point. Keep the same language."),
        LONGER("➕ Longer", "Expand the text with a little more detail. Keep the same language."),
        EMOJI("😀 Add emoji", "Add a few fitting emoji to the text without changing the words. Keep the same language."),
        REPLY("💬 Reply", "Write a short, natural reply to this message, in the same language as the message."),
    }

    val isConfigured get() = prefs.aiUrl.isNotEmpty()

    suspend fun run(action: Action, text: String) = complete(action.instruction, text)

    suspend fun translate(text: String, target: String) =
        complete("Translate the text into $target. Keep names, emoji and formatting.", text)

    suspend fun custom(instruction: String, text: String): String =
        if (text.isBlank()) complete("Write what the user asks for. Keep it ready to send.", instruction)
        else complete(instruction, text)

    /** Finishes the sentence you are typing (✨ in the suggestion strip). */
    suspend fun continueText(text: String, examples: List<String> = emptyList()): String {
        val ex = if (examples.isEmpty()) "" else
            " Examples of how this user writes:\n" + examples.takeLast(6).joinToString("\n") { "- $it" } + "\n"
        val out = complete(
            "Continue the user's text with the next few words, at most one sentence, in the same language and tone." + ex +
                " Reply with only the new words that come after the text, never repeat the text.",
            text.takeLast(1200)
        )
        return out.removePrefix(text.takeLast(40)).trimEnd()
    }

    /** 💬 chat panel: a normal conversation. history = (role, text) with role "user" or "assistant". */
    suspend fun chat(history: List<Pair<String, String>>): String {
        val system = "You are a helpful assistant inside a phone keyboard. Answer clearly and briefly, " +
            "in the language the user writes in. Use plain text, no markdown." + personaPart()
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        history.takeLast(12).forEach { (role, text) -> messages.put(JSONObject().put("role", role).put("content", text)) }
        return send(messages)
    }

    private fun personaPart(): String {
        var p = prefs.aiPersona.takeIf { it.isNotEmpty() }?.let { " Always follow this style from the user: $it" } ?: ""
        if (prefs.aiLearn && prefs.learnedStyle.isNotEmpty()) p += " How this user usually writes (learned from their own messages): ${prefs.learnedStyle}"
        return p
    }

    /** Asks your AI to describe how you write, from sentences you typed. */
    suspend fun learnStyle(samples: List<String>): String {
        if (samples.size < 5) return ""
        val text = samples.takeLast(60).joinToString("\n") { "- $it" }
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content",
                "You study how one person writes text messages. Describe their writing style in at most 4 short sentences, " +
                    "written as instructions for someone who must write exactly like them: which language(s), tone, typical length, " +
                    "slang and abbreviations, emoji use, punctuation and capital letters. Do not quote private details. " +
                    "Reply with only the description."))
            .put(JSONObject().put("role", "user").put("content", text))
        return send(messages)
    }

    private suspend fun complete(instruction: String, text: String): String {
        val system = "You are a writing assistant inside a phone keyboard. $instruction " +
            "Reply with only the resulting text: no quotes, no explanations, no preamble." + personaPart()
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", text))
        return send(messages)
    }

    private suspend fun send(messages: JSONArray): String = withContext(Dispatchers.IO) {
        if (!isConfigured) throw AiException("Add your AI server in OmniKey settings first.")

        val base = prefs.aiUrl
        val openAi = prefs.aiProvider == "openai"
        val endpoint = if (openAi) {
            if (base.endsWith("/v1")) "$base/chat/completions" else "$base/v1/chat/completions"
        } else "$base/api/chat"

        val model = prefs.aiModel.ifEmpty { pickModel() }
        val body = JSONObject().put("model", model).put("messages", messages).put("stream", false)
        val temp = prefs.aiTemperature
        if (openAi) body.put("temperature", temp) else body.put("options", JSONObject().put("temperature", temp))

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            if (prefs.aiKey.isNotEmpty()) setRequestProperty("Authorization", "Bearer ${prefs.aiKey}")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw AiException("Server answered $code: ${resp.take(160)}")
            val json = JSONObject(resp)
            val out = if (openAi) {
                json.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            } else {
                json.getJSONObject("message").getString("content")
            }
            cleanup(out)
        } catch (e: AiException) {
            throw e
        } catch (e: Exception) {
            throw AiException("Couldn't reach the AI server (${e.javaClass.simpleName}). Check the address in settings.")
        } finally {
            conn.disconnect()
        }
    }

    /** Models on the server (Ollama /api/tags, or /v1/models for OpenAI-compatible). Blocking. */
    fun listModels(): List<String> {
        val base = prefs.aiUrl
        val openAi = prefs.aiProvider == "openai"
        val url = if (openAi) (if (base.endsWith("/v1")) "$base/models" else "$base/v1/models") else "$base/api/tags"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            if (prefs.aiKey.isNotEmpty()) setRequestProperty("Authorization", "Bearer ${prefs.aiKey}")
        }
        try {
            if (conn.responseCode !in 200..299) throw AiException("Server answered ${conn.responseCode} when listing models")
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val arr = if (openAi) json.getJSONArray("data") else json.getJSONArray("models")
            return (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                if (openAi) o.getString("id") else o.optString("name", o.optString("model"))
            }.filter { it.isNotBlank() }
        } finally { conn.disconnect() }
    }

    /** No model chosen: use the first chat model on the server and remember it. */
    private fun pickModel(): String {
        val models = runCatching { listModels() }.getOrElse {
            throw AiException("Couldn't get the model list from ${prefs.aiUrl}. Check the address in settings.")
        }
        val chat = models.firstOrNull { !it.contains("embed", ignoreCase = true) }
            ?: throw AiException("Your server has no models yet. Run: ollama pull llama3.1")
        prefs.setAiModel(chat)
        return chat
    }

    private fun cleanup(s: String): String {
        // Drop <think> blocks from reasoning models and stray wrapping quotes.
        var t = s.replace(Regex("(?s)<think>.*?</think>"), "").trim()
        if (t.length > 1 && t.startsWith("\"") && t.endsWith("\"")) t = t.substring(1, t.length - 1)
        return t.trim()
    }
}
