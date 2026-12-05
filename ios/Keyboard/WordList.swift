import Foundation
import UIKit

/// Word list for completions and swipe typing. Spelling fixes come from Apple's UITextChecker.
final class WordList {
    let language: String
    private var freq: [String: Int] = [:]
    private var sorted: [String] = []
    private var userCounts: [String: Int] = [:]
    private let checker = UITextChecker()
    private(set) var loaded = false
    private let learnThreshold = 2

    init(language: String) { self.language = language }

    var checkerLanguage: String { language == "da" ? "da_DK" : "en_US" }

    func load() {
        guard !loaded else { return }
        if let url = Bundle.main.url(forResource: "words_\(language)", withExtension: "txt"),
           let text = try? String(contentsOf: url, encoding: .utf8) {
            for line in text.split(separator: "\n") {
                let parts = line.split(separator: "\t")
                if parts.count == 2 { freq[String(parts[0])] = Int(parts[1]) ?? 1 }
            }
        }
        userCounts = (AppGroup.defaults.dictionary(forKey: "user_words_\(language)") as? [String: Int]) ?? [:]
        for (w, c) in userCounts where c >= learnThreshold { freq[w] = max(freq[w] ?? 0, 140 + min(c, 100)) }
        sorted = freq.keys.sorted()
        loaded = true
    }

    func contains(_ word: String) -> Bool {
        let w = word.lowercased()
        if freq[w] != nil { return true }
        let r = checker.rangeOfMisspelledWord(in: w, range: NSRange(location: 0, length: (w as NSString).length),
                                              startingAt: 0, wrap: false, language: checkerLanguage)
        return r.location == NSNotFound
    }

    func learn(_ word: String) {
        let w = word.lowercased()
        guard w.count >= 2, w.count <= 30, !w.contains(where: \.isNumber) else { return }
        let c = (userCounts[w] ?? 0) + 1
        userCounts[w] = c
        if c >= learnThreshold {
            if freq[w] == nil { sorted.insert(w, at: lowerBound(w)) }
            freq[w] = max(freq[w] ?? 0, 140 + min(c, 100))
        }
        AppGroup.defaults.set(userCounts, forKey: "user_words_\(language)")
    }

    func forget(_ word: String) {
        userCounts[word.lowercased()] = nil
        AppGroup.defaults.set(userCounts, forKey: "user_words_\(language)")
    }

    // MARK: suggestions

    func suggestions(for typed: String, max: Int = 3) -> [String] {
        guard loaded, !typed.isEmpty else { return [] }
        let w = typed.lowercased()
        var out: [String] = []
        // Spelling fix first
        if !contains(w), let fix = correction(for: w) { out.append(fix) }
        // Completions from our list
        var completions: [(String, Double)] = []
        var i = lowerBound(w), scanned = 0
        while i < sorted.count, sorted[i].hasPrefix(w), scanned < 6000 {
            let c = sorted[i]
            if c != w { completions.append((c, Double(freq[c] ?? 0) / 255 - Double(c.count - w.count) * 0.015)) }
            i += 1; scanned += 1
        }
        completions.sort { $0.1 > $1.1 }
        out += completions.prefix(max).map { $0.0 }
        // Apple's completions as a fallback (good for Danish)
        if out.count < max {
            let ns = w as NSString
            let more = checker.completions(forPartialWordRange: NSRange(location: 0, length: ns.length), in: w, language: checkerLanguage) ?? []
            out += more.prefix(max)
        }
        var seen = Set<String>()
        return out.filter { seen.insert($0.lowercased()).inserted }.prefix(max).map { Self.matchCase(typed, $0) }
    }

    /// Fix for a finished word, or nil to leave it alone.
    func autoCorrect(_ typed: String) -> String? {
        guard loaded, typed.count >= 2, typed.allSatisfy({ $0.isLetter || $0 == "'" }) else { return nil }
        let w = typed.lowercased()
        if (userCounts[w] ?? 0) >= 1 || contains(w) { return nil }
        guard let fix = correction(for: w) else { return nil }
        return Self.matchCase(typed, fix)
    }

    private func correction(for w: String) -> String? {
        let ns = w as NSString
        let guesses = checker.guesses(forWordRange: NSRange(location: 0, length: ns.length), in: w, language: checkerLanguage) ?? []
        // Prefer the guess that is most common in our list
        let ranked = guesses.prefix(5).enumerated().map { (idx, g) in (g, Double(freq[g.lowercased()] ?? 0) / 255 - Double(idx) * 0.1) }
        return ranked.max { $0.1 < $1.1 }?.0
    }

    // MARK: swipe

    func decodeSwipe(_ path: String, max: Int = 5) -> [String] {
        let p = Array(path.lowercased())
        guard loaded, p.count >= 2, let first = p.first, let last = p.last else { return [] }
        let lastSet: Set<Character> = [last, p[p.count - 2]]
        var results: [(String, Double)] = []
        let key = String(first)
        var i = lowerBound(key)
        while i < sorted.count, sorted[i].hasPrefix(key) {
            let cand = sorted[i]; i += 1
            guard cand.count >= 2, cand.count <= p.count + 3, let cl = cand.last, lastSet.contains(cl) else { continue }
            guard isSubsequence(Array(cand), p) else { continue }
            let f = Double(freq[cand] ?? 0) / 255
            let coverage = Double(cand.count) / Double(p.count)
            results.append((cand, f * 1.4 + coverage * 1.2 + (cl == last ? 0.3 : 0)))
        }
        return results.sorted { $0.1 > $1.1 }.prefix(max).map { $0.0 }
    }

    private func isSubsequence(_ word: [Character], _ path: [Character]) -> Bool {
        var j = 0
        for c in word {
            if j > 0 && path[j - 1] == c { continue }
            while j < path.count && path[j] != c { j += 1 }
            if j == path.count { return false }
            j += 1
        }
        return true
    }

    private func lowerBound(_ prefix: String) -> Int {
        var lo = 0, hi = sorted.count
        while lo < hi {
            let mid = (lo + hi) / 2
            if sorted[mid] < prefix { lo = mid + 1 } else { hi = mid }
        }
        return lo
    }

    static func matchCase(_ typed: String, _ word: String) -> String {
        if typed.count > 1 && typed.allSatisfy({ !$0.isLetter || $0.isUppercase }) { return word.uppercased() }
        if typed.first?.isUppercase == true { return word.prefix(1).uppercased() + word.dropFirst() }
        return word
    }
}
