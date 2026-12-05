import Foundation

/// Emoji per category plus search words, loaded from emoji.tsv (made by tools/gen_emoji.py).
enum EmojiData {
    struct Store {
        var categories: [(icon: String, name: String)] = []
        var emoji: [String: [String]] = [:]
        var keywords: [(emoji: String, words: String)] = []
    }

    static let store: Store = {
        var s = Store()
        guard let url = Bundle.main.url(forResource: "emoji", withExtension: "tsv"),
              let text = try? String(contentsOf: url, encoding: .utf8) else { return s }
        var seen = Set<String>()
        for line in text.split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init)
            guard p.count >= 3 else { continue }
            if s.emoji[p[0]] == nil { s.categories.append((p[1], p[0])) }
            s.emoji[p[0], default: []].append(p[2])
            if p.count > 3, seen.insert(p[2]).inserted { s.keywords.append((p[2], p[3])) }
        }
        return s
    }()

    static var categories: [(icon: String, name: String)] { store.categories }
    static var emoji: [String: [String]] { store.emoji }
    static var keywords: [(emoji: String, words: String)] { store.keywords }
}
