import Foundation

/// Talks to your own Ollama server (default) or any OpenAI-compatible API.
/// In the keyboard this needs "Allow Full Access".
struct AIClient {
    struct AIError: LocalizedError { let message: String; var errorDescription: String? { message } }

    enum Action: String, CaseIterable, Identifiable {
        case fix = "✅ Fix grammar", rewrite = "✍️ Rewrite", formal = "🎩 Formal", casual = "😎 Casual"
        case shorter = "✂️ Shorter", longer = "➕ Longer", emoji = "😀 Add emoji", reply = "💬 Reply"
        var id: String { rawValue }
        var instruction: String {
            switch self {
            case .fix: return "Fix spelling, grammar and punctuation. Keep the same language, meaning and tone."
            case .rewrite: return "Rewrite the text so it reads clearly and naturally. Keep the same language and meaning."
            case .formal: return "Rewrite the text in a polite, professional tone. Keep the same language."
            case .casual: return "Rewrite the text in a relaxed, friendly tone. Keep the same language."
            case .shorter: return "Make the text shorter and more to the point. Keep the same language."
            case .longer: return "Expand the text with a little more detail. Keep the same language."
            case .emoji: return "Add a few fitting emoji to the text without changing the words. Keep the same language."
            case .reply: return "Write a short, natural reply to this message, in the same language as the message."
            }
        }
    }

    static let languages = ["English", "Danish", "German", "Swedish", "Norwegian", "Spanish", "French", "Italian",
                            "Dutch", "Polish", "Portuguese", "Ukrainian", "Turkish", "Arabic", "Chinese", "Japanese", "Korean"]

    var settings = KeyboardSettings()
    var isConfigured: Bool { !settings.aiURL.isEmpty }

    func run(_ action: Action, text: String) async throws -> String { try await complete(action.instruction, text) }
    func translate(_ text: String, to target: String) async throws -> String {
        try await complete("Translate the text into \(target). Keep names, emoji and formatting.", text)
    }
    func custom(_ instruction: String, text: String) async throws -> String {
        text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? try await complete("Write what the user asks for. Keep it ready to send.", instruction)
            : try await complete(instruction, text)
    }

    private func complete(_ instruction: String, _ text: String) async throws -> String {
        guard isConfigured else { throw AIError(message: "Add your AI server in the OmniKey app first.") }
        let openAI = settings.aiProvider == "openai"
        let base = settings.aiURL
        let endpoint = openAI ? (base.hasSuffix("/v1") ? base + "/chat/completions" : base + "/v1/chat/completions") : base + "/api/chat"
        guard let url = URL(string: endpoint) else { throw AIError(message: "The server address isn't valid.") }

        let system = "You are a writing assistant inside a phone keyboard. \(instruction) Reply with only the resulting text: no quotes, no explanations, no preamble."
        var body: [String: Any] = [
            "model": settings.aiModel,
            "stream": false,
            "messages": [["role": "system", "content": system], ["role": "user", "content": text]],
        ]
        if openAI { body["temperature"] = 0.4 } else { body["options"] = ["temperature": 0.4] }

        var req = URLRequest(url: url, timeoutInterval: 120)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if !settings.aiKey.isEmpty { req.setValue("Bearer \(settings.aiKey)", forHTTPHeaderField: "Authorization") }
        req.httpBody = try JSONSerialization.data(withJSONObject: body)

        let data: Data, resp: URLResponse
        do { (data, resp) = try await URLSession.shared.data(for: req) }
        catch { throw AIError(message: "Couldn't reach the AI server. Check the address, and that Full Access is on.") }
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(code) else {
            throw AIError(message: "Server answered \(code): \(String(data: data, encoding: .utf8)?.prefix(160) ?? "")")
        }
        let json = try JSONSerialization.jsonObject(with: data) as? [String: Any]
        let content: String?
        if openAI {
            content = ((json?["choices"] as? [[String: Any]])?.first?["message"] as? [String: Any])?["content"] as? String
        } else {
            content = (json?["message"] as? [String: Any])?["content"] as? String
        }
        guard var out = content else { throw AIError(message: "The AI sent back an empty answer.") }
        if let r = out.range(of: "(?s)<think>.*?</think>", options: .regularExpression) { out.removeSubrange(r) }
        out = out.trimmingCharacters(in: .whitespacesAndNewlines)
        if out.count > 1, out.hasPrefix("\""), out.hasSuffix("\"") { out = String(out.dropFirst().dropLast()) }
        return out
    }
}
