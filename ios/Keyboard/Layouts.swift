import Foundation

enum KeyType { case char, shift, delete, enter, space, symbols, letters, moreSymbols, globe, emoji, spacer }

struct KeyDef: Identifiable {
    let id = UUID()
    let label: String
    var type: KeyType = .char
    var width: Double = 1
    var popup: [String] = []
    var hint: String? = nil
}

struct KeyLayout {
    let id: String
    let rows: [[KeyDef]]
    var isLetters: Bool { id.hasPrefix("letters") }
}

enum Layouts {
    private static let accents: [String: [String]] = [
        "a": ["à", "á", "â", "ä", "ã", "æ", "å"], "e": ["é", "è", "ê", "ë", "€"], "i": ["í", "ì", "î", "ï"],
        "o": ["ó", "ò", "ô", "ö", "õ", "ø", "œ"], "u": ["ú", "ù", "û", "ü"], "c": ["ç", "ć", "č"],
        "n": ["ñ", "ń"], "s": ["ß", "ś", "š", "$"], "y": ["ý", "ÿ"], "z": ["ž", "ź", "ż"], "l": ["ł"],
        "æ": ["ä"], "ø": ["ö", "œ"], "å": ["ä", "á"],
    ]
    private static let numbers = (1...9).map(String.init) + ["0"]

    private static func row(_ chars: String, hints: Bool = false) -> [KeyDef] {
        chars.enumerated().map { i, ch in
            let s = String(ch)
            let hint = hints && i < 10 ? numbers[i] : nil
            return KeyDef(label: s, popup: (hint.map { [$0] } ?? []) + (accents[s] ?? []), hint: hint)
        }
    }

    private static func bottom(globe: Bool) -> [KeyDef] {
        var r: [KeyDef] = [KeyDef(label: "123", type: .symbols, width: 1.4)]
        if globe { r.append(KeyDef(label: "🌐", type: .globe)) }
        r.append(KeyDef(label: "😊", type: .emoji))
        r.append(KeyDef(label: ",", popup: [";", ":", "'", "\""]))
        r.append(KeyDef(label: "space", type: .space, width: globe ? 3.6 : 4.6))
        r.append(KeyDef(label: ".", popup: ["!", "?", "…", "-", "/", "@", "#", "&"]))
        r.append(KeyDef(label: "return", type: .enter, width: 1.8))
        return r
    }

    static func letters(_ lang: String, numberRow: Bool, globe: Bool) -> KeyLayout {
        var rows: [[KeyDef]] = []
        if numberRow { rows.append(numbers.map { KeyDef(label: $0) }) }
        let hints = !numberRow
        if lang == "da" {
            rows.append(row("qwertyuiopå", hints: hints))
            rows.append(row("asdfghjklæø"))
        } else {
            rows.append(row("qwertyuiop", hints: hints))
            rows.append([KeyDef(label: "", type: .spacer, width: 0.5)] + row("asdfghjkl") + [KeyDef(label: "", type: .spacer, width: 0.5)])
        }
        rows.append([KeyDef(label: "⇧", type: .shift, width: 1.5)] + row("zxcvbnm") + [KeyDef(label: "⌫", type: .delete, width: 1.5)])
        rows.append(bottom(globe: globe))
        return KeyLayout(id: "letters_\(lang)", rows: rows)
    }

    static func symbols(globe: Bool) -> KeyLayout {
        KeyLayout(id: "symbols", rows: [
            numbers.map { KeyDef(label: $0) },
            ["-", "/", ":", ";", "(", ")", "€", "&", "@", "\""].map {
                KeyDef(label: $0, popup: $0 == "€" ? ["$", "£", "¥", "kr"] : $0 == "\"" ? ["“", "”", "„", "«", "»"] : [])
            },
            [KeyDef(label: "#+=", type: .moreSymbols, width: 1.5)] + [".", ",", "?", "!", "'"].map { KeyDef(label: $0, width: 1.4) }
                + [KeyDef(label: "⌫", type: .delete, width: 1.5)],
            [KeyDef(label: "ABC", type: .letters, width: 1.4)] + (globe ? [KeyDef(label: "🌐", type: .globe)] : [])
                + [KeyDef(label: "😊", type: .emoji), KeyDef(label: "space", type: .space, width: globe ? 4.6 : 5.6),
                   KeyDef(label: "return", type: .enter, width: 1.8)],
        ])
    }

    static func moreSymbols(globe: Bool) -> KeyLayout {
        KeyLayout(id: "more", rows: [
            ["[", "]", "{", "}", "#", "%", "^", "*", "+", "="].map { KeyDef(label: $0) },
            ["_", "\\", "|", "~", "<", ">", "$", "£", "¥", "•"].map { KeyDef(label: $0) },
            [KeyDef(label: "123", type: .symbols, width: 1.5)] + [".", ",", "?", "!", "'"].map { KeyDef(label: $0, width: 1.4) }
                + [KeyDef(label: "⌫", type: .delete, width: 1.5)],
            [KeyDef(label: "ABC", type: .letters, width: 1.4)] + (globe ? [KeyDef(label: "🌐", type: .globe)] : [])
                + [KeyDef(label: "😊", type: .emoji), KeyDef(label: "space", type: .space, width: globe ? 4.6 : 5.6),
                   KeyDef(label: "return", type: .enter, width: 1.8)],
        ])
    }

    static func numberPad() -> KeyLayout {
        KeyLayout(id: "numpad", rows: [
            [KeyDef(label: "1"), KeyDef(label: "2"), KeyDef(label: "3"), KeyDef(label: "-", width: 0.8)],
            [KeyDef(label: "4"), KeyDef(label: "5"), KeyDef(label: "6"), KeyDef(label: ",", width: 0.8)],
            [KeyDef(label: "7"), KeyDef(label: "8"), KeyDef(label: "9"), KeyDef(label: "⌫", type: .delete, width: 0.8)],
            [KeyDef(label: "."), KeyDef(label: "0", popup: ["+"]), KeyDef(label: "space", type: .space), KeyDef(label: "return", type: .enter, width: 0.8)],
        ])
    }
}
