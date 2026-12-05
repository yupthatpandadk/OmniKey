import SwiftUI
import UIKit

enum ShiftState { case off, on, locked }
enum PanelKind: String { case emoji, gif, clipboard, tools, ai, translate }

struct InternalInput {
    var hint: String
    var text: String
    var returnTo: PanelKind?
    var onDone: (String) -> Void
}

/// All typing logic for the iOS keyboard. Views read from it, keys call into it.
@MainActor
final class KeyboardState: ObservableObject {
    weak var controller: KeyboardViewController?

    @Published var layout: KeyLayout = Layouts.letters("en", numberRow: true, globe: true)
    @Published var shift: ShiftState = .off
    @Published var suggestions: [String] = []
    @Published var panel: PanelKind?
    @Published var theme: KeyboardTheme = KeyboardTheme.current()
    @Published var internalInput: InternalInput?
    @Published var toast: String?
    @Published var oneHanded = "off"

    var settings = KeyboardSettings()
    private var wordLists: [String: WordList] = [:]
    private var lastAutoCorrect: (typed: String, fixed: String)?
    private var swipeWord: String?          // last swiped word, so a tap on an alternative can replace it
    private var swipePendingSpace = false
    private var lastSpace = Date.distantPast
    private var lastShiftTap = Date.distantPast
    private let impact = UIImpactFeedbackGenerator(style: .light)

    var proxy: UITextDocumentProxy? { controller?.textDocumentProxy }
    var hasFullAccess: Bool { controller?.hasFullAccess ?? false }
    var showGlobe: Bool { controller?.needsInputModeSwitchKey ?? true }
    var words: WordList? { wordLists[settings.currentLanguage] }
    var keyHeight: CGFloat { 50 * settings.keyHeight }
    var keysHeight: CGFloat { CGFloat(lettersLayout().rows.count) * keyHeight + 8 }

    // MARK: setup

    func reload() {
        settings = KeyboardSettings()
        theme = KeyboardTheme.current(settings)
        oneHanded = settings.oneHanded
        for lang in settings.languages where wordLists[lang] == nil {
            let list = WordList(language: lang)
            wordLists[lang] = list
            DispatchQueue.global(qos: .userInitiated).async { list.load() }
        }
        chooseLayout()
        updateShift()
        updateSuggestions()
    }

    func lettersLayout() -> KeyLayout {
        Layouts.letters(settings.currentLanguage, numberRow: settings.numberRow, globe: showGlobe || settings.languages.count > 1)
    }

    func chooseLayout() {
        switch proxy?.keyboardType ?? .default {
        case .numberPad, .phonePad, .decimalPad, .asciiCapableNumberPad: layout = Layouts.numberPad()
        case .numbersAndPunctuation: layout = Layouts.symbols(globe: showGlobe)
        default: layout = lettersLayout()
        }
    }

    // MARK: feedback

    func feedback() {
        if settings.sound { UIDevice.current.playInputClick() }
        if settings.haptics && hasFullAccess { impact.impactOccurred() }
    }

    func show(_ message: String) {
        toast = message
        Task { [weak self] in
            try? await Task.sleep(nanoseconds: 2_200_000_000)
            if self?.toast == message { self?.toast = nil }
        }
    }

    // MARK: keys

    func tap(_ key: KeyDef) {
        if internalInput != nil { internalKey(key); return }
        switch key.type {
        case .char: if !key.label.isEmpty { type(key.label) }
        case .space: space()
        case .delete: delete()
        case .enter: enter()
        case .shift: toggleShift()
        case .symbols: layout = Layouts.symbols(globe: showGlobe)
        case .moreSymbols: layout = Layouts.moreSymbols(globe: showGlobe)
        case .letters: layout = lettersLayout(); updateShift()
        case .globe: globeTapped()
        case .emoji: open(.emoji)
        case .spacer: break
        }
    }

    func popupChosen(_ s: String) {
        let text = shift != .off && layout.isLetters ? s.uppercased() : s
        if internalInput != nil { internalInput?.text += text; return }
        type(text, alreadyCased: true)
    }

    private func cased(_ s: String) -> String { shift != .off && layout.isLetters ? s.uppercased() : s }

    func type(_ label: String, alreadyCased: Bool = false) {
        guard let proxy else { return }
        let ch = alreadyCased ? label : cased(label)
        lastAutoCorrect = nil
        let isWordChar = ch.allSatisfy { $0.isLetter || $0.isNumber || $0 == "'" || $0 == "-" }
        if swipePendingSpace && isWordChar { proxy.insertText(" ") }
        swipePendingSpace = false; swipeWord = nil
        if !isWordChar { autocorrectCurrentWord() }
        proxy.insertText(ch)
        if shift == .on { shift = .off }
        if !isWordChar { updateShift() }
        updateSuggestions()
    }

    func space() {
        guard let proxy else { return }
        swipePendingSpace = false; swipeWord = nil
        let before = proxy.documentContextBeforeInput ?? ""
        if settings.doubleSpace, Date().timeIntervalSince(lastSpace) < 0.45, before.hasSuffix(" "),
           let prev = before.dropLast().last, prev.isLetter || prev.isNumber {
            proxy.deleteBackward()
            proxy.insertText(". ")
            lastSpace = .distantPast
        } else {
            autocorrectCurrentWord()
            proxy.insertText(" ")
            lastSpace = Date()
        }
        if let w = lastTypedWord(), settings.learn, lastAutoCorrect == nil { words?.learn(w) }
        updateShift()
        updateSuggestions()
    }

    func delete() {
        guard let proxy else { return }
        swipePendingSpace = false; swipeWord = nil
        if let undo = lastAutoCorrect {
            lastAutoCorrect = nil
            let before = proxy.documentContextBeforeInput ?? ""
            if before.hasSuffix(undo.fixed + " ") {
                for _ in 0..<(undo.fixed.count + 1) { proxy.deleteBackward() }
                proxy.insertText(undo.typed)
                words?.learn(undo.typed)
                updateSuggestions(); return
            }
        }
        proxy.deleteBackward()
        updateShift()
        updateSuggestions()
    }

    func deleteWord() {
        guard let proxy else { return }
        let before = proxy.documentContextBeforeInput ?? ""
        var count = 0
        for ch in before.reversed() { if ch == " " && count == 0 { count += 1; continue }; if ch == " " { break }; count += 1 }
        for _ in 0..<max(count, 1) { proxy.deleteBackward() }
        updateSuggestions()
    }

    func enter() {
        autocorrectCurrentWord()
        proxy?.insertText("\n")
        updateShift()
        updateSuggestions()
    }

    func toggleShift() {
        let now = Date()
        switch shift {
        case .off: shift = .on
        case .on: shift = now.timeIntervalSince(lastShiftTap) < 0.35 ? .locked : .off
        case .locked: shift = .off
        }
        lastShiftTap = now
    }

    func globeTapped() {
        let langs = settings.languages
        if langs.count > 1 {
            let next = langs[((langs.firstIndex(of: settings.currentLanguage) ?? 0) + 1) % langs.count]
            settings.currentLanguage = next
            // After the last language, hand over to the next system keyboard.
            if next == langs.first, showGlobe { controller?.advanceToNextInputMode() }
            layout = lettersLayout()
            updateSuggestions()
        } else {
            controller?.advanceToNextInputMode()
        }
    }

    func moveCursor(_ steps: Int) {
        proxy?.adjustTextPosition(byCharacterOffset: steps)
        swipePendingSpace = false
    }

    var returnLabel: String {
        switch proxy?.returnKeyType ?? .default {
        case .go: return "Go"
        case .search, .google, .yahoo: return "Search"
        case .send: return "Send"
        case .next: return "Next"
        case .done: return "Done"
        case .join: return "Join"
        case .route: return "Route"
        default: return "return"
        }
    }

    var spaceLabel: String { settings.currentLanguage == "da" ? "Dansk" : "English" }

    // MARK: swipe

    func swiped(_ path: String) {
        guard let list = words else { return }
        let found = list.decodeSwipe(path)
        guard let first = found.first.map(applyShiftCase) else { return }
        if internalInput != nil {
            if let t = internalInput?.text, !t.isEmpty, !t.hasSuffix(" ") { internalInput?.text += " " }
            internalInput?.text += first
            return
        }
        guard let proxy else { return }
        if swipePendingSpace { proxy.insertText(" ") }
        else if let last = proxy.documentContextBeforeInput?.last, !last.isWhitespace, !"([{\"'".contains(last) { proxy.insertText(" ") }
        proxy.insertText(first)
        swipeWord = first
        swipePendingSpace = true
        if shift == .on { shift = .off }
        suggestions = Array(found.map(applyShiftCase).prefix(3))
    }

    private func applyShiftCase(_ w: String) -> String {
        switch shift {
        case .locked: return w.uppercased()
        case .on: return w.prefix(1).uppercased() + w.dropFirst()
        case .off: return w
        }
    }

    // MARK: suggestions

    /// Letters right before the cursor (the word being typed).
    func currentWord() -> String {
        let before = proxy?.documentContextBeforeInput ?? ""
        var word = ""
        for ch in before.reversed() {
            if ch.isLetter || ch.isNumber || ch == "'" || ch == "-" { word.insert(ch, at: word.startIndex) } else { break }
        }
        return word
    }

    private func lastTypedWord() -> String? {
        let before = (proxy?.documentContextBeforeInput ?? "").trimmingCharacters(in: .whitespaces)
        let w = before.split(whereSeparator: { !($0.isLetter || $0 == "'") }).last.map(String.init)
        return w
    }

    private func autocorrectCurrentWord() {
        guard settings.autocorrect, let proxy, !isSecure else { return }
        let w = currentWord()
        guard !w.isEmpty, let fix = words?.autoCorrect(w), fix != w else { return }
        for _ in 0..<w.count { proxy.deleteBackward() }
        proxy.insertText(fix)
        lastAutoCorrect = (w, fix)
    }

    private var isSecure: Bool {
        guard let p = proxy else { return false }
        return p.isSecureTextEntry == true || p.keyboardType == .emailAddress || p.keyboardType == .URL
    }

    func updateSuggestions() {
        if swipePendingSpace { return }
        guard panel == nil, let list = words, list.loaded else { suggestions = []; return }
        let w = currentWord()
        guard !w.isEmpty else { suggestions = []; return }
        var s = list.suggestions(for: w)
        if !list.contains(w) { s.insert(w, at: 0) }
        var seen = Set<String>()
        suggestions = Array(s.filter { seen.insert($0).inserted }.prefix(3))
    }

    func pick(_ suggestion: String) {
        guard let proxy else { return }
        feedback()
        if let sw = swipeWord {
            for _ in 0..<sw.count { proxy.deleteBackward() }
            proxy.insertText(suggestion)
            swipeWord = suggestion
            return
        }
        let w = currentWord()
        for _ in 0..<w.count { proxy.deleteBackward() }
        proxy.insertText(suggestion + " ")
        if settings.learn { words?.learn(suggestion) }
        lastAutoCorrect = nil
        suggestions = []
        updateShift()
    }

    func forget(_ word: String) {
        words?.forget(word)
        show("“\(word)” won't be learned any more")
    }

    func updateShift() {
        guard shift != .locked else { return }
        guard settings.autocap, layout.isLetters, let proxy else { shift = .off; return }
        if proxy.autocapitalizationType == UITextAutocapitalizationType.none { shift = .off; return }
        let before = proxy.documentContextBeforeInput ?? ""
        let trimmed = before.trimmingCharacters(in: .whitespaces)
        if before.isEmpty || before.hasSuffix("\n") { shift = .on; return }
        if before.hasSuffix(" "), let last = trimmed.last, ".!?".contains(last) { shift = .on; return }
        shift = .off
    }

    // MARK: panels & internal text field

    func open(_ kind: PanelKind) {
        feedback()
        swipePendingSpace = false
        if kind == .clipboard { captureClipboard() }
        panel = panel == kind ? nil : kind
        suggestions = []
    }

    func closePanel() {
        panel = nil
        chooseLayout()
        updateSuggestions()
    }

    func askText(_ hint: String, initial: String = "", onDone: @escaping (String) -> Void) {
        internalInput = InternalInput(hint: hint, text: initial, returnTo: panel, onDone: onDone)
        panel = nil
        layout = lettersLayout()
        shift = .off
    }

    func finishInternal(_ done: Bool) {
        guard let input = internalInput else { return }
        internalInput = nil
        panel = input.returnTo
        if done { input.onDone(input.text.trimmingCharacters(in: .whitespaces)) }
    }

    private func internalKey(_ key: KeyDef) {
        switch key.type {
        case .char: internalInput?.text += cased(key.label); if shift == .on { shift = .off }
        case .space: internalInput?.text += " "
        case .delete: if internalInput?.text.isEmpty == false { internalInput?.text.removeLast() }
        case .enter: finishInternal(true)
        case .shift: toggleShift()
        case .symbols: layout = Layouts.symbols(globe: showGlobe)
        case .moreSymbols: layout = Layouts.moreSymbols(globe: showGlobe)
        case .letters: layout = lettersLayout()
        case .globe, .emoji, .spacer: break
        }
    }

    // MARK: text helpers for AI / tools

    func insert(_ text: String) {
        swipePendingSpace = false
        proxy?.insertText(text)
    }

    /// Selected text, or everything the keyboard can see around the cursor.
    func fieldText() -> (text: String, selection: Bool) {
        guard let p = proxy else { return ("", false) }
        if let sel = p.selectedText, !sel.isEmpty { return (sel, true) }
        return ((p.documentContextBeforeInput ?? "") + (p.documentContextAfterInput ?? ""), false)
    }

    /// Replaces the selection, or the visible text around the cursor.
    func replaceField(with text: String, selection: Bool) {
        guard let p = proxy else { return }
        if selection {
            p.insertText(text) // typing over a selection replaces it
            return
        }
        let after = p.documentContextAfterInput ?? ""
        if !after.isEmpty { p.adjustTextPosition(byCharacterOffset: after.count) }
        // Delete in rounds: the proxy only shows part of long texts at a time.
        for _ in 0..<20 {
            let before = p.documentContextBeforeInput ?? ""
            if before.isEmpty { break }
            for _ in 0..<before.count { p.deleteBackward() }
        }
        p.insertText(text)
    }

    func moveToStart() {
        guard let p = proxy else { return }
        for _ in 0..<20 {
            let n = (p.documentContextBeforeInput ?? "").count
            if n == 0 { break }
            p.adjustTextPosition(byCharacterOffset: -n)
        }
    }

    func moveToEnd() {
        guard let p = proxy else { return }
        for _ in 0..<20 {
            let n = (p.documentContextAfterInput ?? "").count
            if n == 0 { break }
            p.adjustTextPosition(byCharacterOffset: n)
        }
    }

    func moveWord(left: Bool) {
        guard let p = proxy else { return }
        let text = left ? String((p.documentContextBeforeInput ?? "").reversed()) : (p.documentContextAfterInput ?? "")
        var n = 0, seenLetter = false
        for ch in text {
            if ch.isLetter || ch.isNumber { seenLetter = true } else if seenLetter { break }
            n += 1
        }
        p.adjustTextPosition(byCharacterOffset: left ? -n : n)
    }

    // MARK: clipboard

    func captureClipboard() {
        guard hasFullAccess, settings.clipboardHistory else { return }
        let pb = UIPasteboard.general
        let lastCount = AppGroup.defaults.integer(forKey: "pasteboard_change_count")
        guard pb.changeCount != lastCount else { return }
        AppGroup.defaults.set(pb.changeCount, forKey: "pasteboard_change_count")
        if pb.hasStrings, let s = pb.string { ClipboardStore.shared.add(s) }
    }

    func copy(_ text: String) {
        guard hasFullAccess else { show("Turn on Full Access to copy"); return }
        UIPasteboard.general.string = text
        AppGroup.defaults.set(UIPasteboard.general.changeCount, forKey: "pasteboard_change_count")
    }
}
