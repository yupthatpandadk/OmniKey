import Foundation
import SwiftUI

/// Settings shared between the OmniKey app and the keyboard through an App Group.
/// Change the group id here AND in both .entitlements files if you use your own bundle ids.
enum AppGroup {
    static let id = "group.com.omnikey.app"
    static var defaults: UserDefaults { UserDefaults(suiteName: id) ?? .standard }
    static var container: URL {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: id)
            ?? FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    }
    static var backgroundImageURL: URL { container.appendingPathComponent("keyboard_background.jpg") }
    static var stickersDir: URL {
        let url = container.appendingPathComponent("stickers", isDirectory: true)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }
}

enum K {
    static let languages = "languages"            // "en,da"
    static let currentLanguage = "current_language"
    static let autocorrect = "autocorrect"
    static let autocap = "autocap"
    static let swipe = "swipe_typing"
    static let doubleSpace = "double_space_period"
    static let learn = "learn_words"
    static let numberRow = "number_row"
    static let haptics = "haptics"
    static let sound = "key_sound"
    static let keyHeight = "key_height"
    static let oneHanded = "one_handed"
    static let theme = "theme"
    static let keyOpacity = "key_opacity"
    static let customKey = "custom_key_color"
    static let customText = "custom_text_color"
    static let customAccent = "custom_accent_color"
    static let clipboardHistory = "clipboard_history"
    static let aiProvider = "ai_provider"
    static let aiURL = "ai_url"
    static let aiModel = "ai_model"
    static let aiKey = "ai_key"
    static let translateTarget = "translate_target"
    static let giphyKey = "giphy_key"
    static let gifRating = "gif_rating"
}

/// Read-only snapshot used by the keyboard and the shared helpers.
struct KeyboardSettings {
    private let d = AppGroup.defaults

    private func bool(_ key: String, _ def: Bool) -> Bool { d.object(forKey: key) == nil ? def : d.bool(forKey: key) }
    private func string(_ key: String, _ def: String) -> String { d.string(forKey: key) ?? def }
    private func int(_ key: String, _ def: Int) -> Int { d.object(forKey: key) == nil ? def : d.integer(forKey: key) }

    var languages: [String] {
        let list = string(K.languages, "en,da").split(separator: ",").map(String.init).filter { !$0.isEmpty }
        return list.isEmpty ? ["en"] : list
    }
    var currentLanguage: String {
        get { let c = string(K.currentLanguage, ""); return languages.contains(c) ? c : languages[0] }
        nonmutating set { d.set(newValue, forKey: K.currentLanguage) }
    }
    var autocorrect: Bool { bool(K.autocorrect, true) }
    var autocap: Bool { bool(K.autocap, true) }
    var swipe: Bool { bool(K.swipe, true) }
    var doubleSpace: Bool { bool(K.doubleSpace, true) }
    var learn: Bool { bool(K.learn, true) }
    var numberRow: Bool { bool(K.numberRow, true) }
    var haptics: Bool { bool(K.haptics, true) }
    var sound: Bool { bool(K.sound, true) }
    var keyHeight: Double { Double(int(K.keyHeight, 100)) / 100.0 }
    var oneHanded: String {
        get { string(K.oneHanded, "off") }
        nonmutating set { d.set(newValue, forKey: K.oneHanded) }
    }
    var themeId: String { string(K.theme, "midnight") }
    var keyOpacity: Double { Double(int(K.keyOpacity, 70)) / 100.0 }
    var customKey: String { string(K.customKey, "#2A2F3A") }
    var customText: String { string(K.customText, "#FFFFFF") }
    var customAccent: String { string(K.customAccent, "#7C5CFF") }
    var clipboardHistory: Bool { bool(K.clipboardHistory, true) }
    var aiProvider: String { string(K.aiProvider, "ollama") }
    var aiURL: String {
        var s = string(K.aiURL, "").trimmingCharacters(in: .whitespaces)
        while s.hasSuffix("/") { s.removeLast() }
        return s
    }
    var aiModel: String { string(K.aiModel, "llama3.1") }
    var aiKey: String { string(K.aiKey, "").trimmingCharacters(in: .whitespaces) }
    var translateTarget: String {
        get { string(K.translateTarget, "English") }
        nonmutating set { d.set(newValue, forKey: K.translateTarget) }
    }
    var giphyKey: String { string(K.giphyKey, "").trimmingCharacters(in: .whitespaces) }
    var gifRating: String { string(K.gifRating, "pg-13") }
}

extension Color {
    init(hex: String) {
        var s = hex.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "#", with: "")
        if s.count == 6 { s = "FF" + s }
        let v = UInt64(s, radix: 16) ?? 0xFF000000
        self.init(.sRGB,
                  red: Double((v >> 16) & 0xFF) / 255,
                  green: Double((v >> 8) & 0xFF) / 255,
                  blue: Double(v & 0xFF) / 255,
                  opacity: Double((v >> 24) & 0xFF) / 255)
    }
}
