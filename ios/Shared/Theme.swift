import SwiftUI
import UIKit

struct KeyboardTheme: Identifiable {
    let id: String
    let name: String
    var background: Color
    var key: Color
    var keyPressed: Color
    var specialKey: Color
    var text: Color
    var hint: Color
    var accent: Color
    var strip: Color
    var shadow: Color
    var onAccent: Color = .white
    var backgroundImage: UIImage? = nil

    static let presets: [KeyboardTheme] = [
        .init(id: "midnight", name: "Midnight", background: Color(hex: "#12141A"), key: Color(hex: "#262A34"), keyPressed: Color(hex: "#3A4050"), specialKey: Color(hex: "#1C1F27"), text: Color(hex: "#F2F4F8"), hint: Color(hex: "#8A90A0"), accent: Color(hex: "#7C5CFF"), strip: Color(hex: "#171A21"), shadow: Color(hex: "#0B0C10")),
        .init(id: "light", name: "Light", background: Color(hex: "#E8EAEE"), key: Color(hex: "#FFFFFF"), keyPressed: Color(hex: "#D5D9E0"), specialKey: Color(hex: "#C9CED8"), text: Color(hex: "#1B1E24"), hint: Color(hex: "#7A808C"), accent: Color(hex: "#2563EB"), strip: Color(hex: "#F1F3F6"), shadow: Color(hex: "#B9BEC8")),
        .init(id: "amoled", name: "AMOLED Black", background: Color(hex: "#000000"), key: Color(hex: "#111111"), keyPressed: Color(hex: "#2A2A2A"), specialKey: Color(hex: "#0A0A0A"), text: .white, hint: Color(hex: "#777777"), accent: Color(hex: "#22D3EE"), strip: .black, shadow: .black, onAccent: .black),
        .init(id: "ocean", name: "Ocean", background: Color(hex: "#0B2233"), key: Color(hex: "#123A55"), keyPressed: Color(hex: "#1D5578"), specialKey: Color(hex: "#0E2D44"), text: Color(hex: "#E6F6FF"), hint: Color(hex: "#86B7D3"), accent: Color(hex: "#38BDF8"), strip: Color(hex: "#0A1E2D"), shadow: Color(hex: "#061520"), onAccent: .black),
        .init(id: "forest", name: "Forest", background: Color(hex: "#14221A"), key: Color(hex: "#1F3628"), keyPressed: Color(hex: "#2E4E3A"), specialKey: Color(hex: "#182B20"), text: Color(hex: "#E9F5EC"), hint: Color(hex: "#8DB49A"), accent: Color(hex: "#4ADE80"), strip: Color(hex: "#111D16"), shadow: Color(hex: "#0A130E"), onAccent: .black),
        .init(id: "sunset", name: "Sunset", background: Color(hex: "#2A1420"), key: Color(hex: "#45202F"), keyPressed: Color(hex: "#5E2C40"), specialKey: Color(hex: "#361A27"), text: Color(hex: "#FFEFF3"), hint: Color(hex: "#D49AAE"), accent: Color(hex: "#FB7185"), strip: Color(hex: "#24111B"), shadow: Color(hex: "#170A11")),
        .init(id: "candy", name: "Candy", background: Color(hex: "#FCE7F3"), key: .white, keyPressed: Color(hex: "#FBCFE8"), specialKey: Color(hex: "#F9A8D4"), text: Color(hex: "#4A1D3A"), hint: Color(hex: "#A0668A"), accent: Color(hex: "#DB2777"), strip: Color(hex: "#FDF2F8"), shadow: Color(hex: "#F0ABD0")),
        .init(id: "neon", name: "Neon", background: Color(hex: "#0A0014"), key: Color(hex: "#170A2B"), keyPressed: Color(hex: "#2A1250"), specialKey: Color(hex: "#10051F"), text: Color(hex: "#E0FF4F"), hint: Color(hex: "#9D7BD8"), accent: Color(hex: "#FF2BD6"), strip: Color(hex: "#07000F"), shadow: Color(hex: "#FF2BD6")),
        .init(id: "nord", name: "Nord", background: Color(hex: "#2E3440"), key: Color(hex: "#3B4252"), keyPressed: Color(hex: "#4C566A"), specialKey: Color(hex: "#353C4A"), text: Color(hex: "#ECEFF4"), hint: Color(hex: "#A3ABBA"), accent: Color(hex: "#88C0D0"), strip: Color(hex: "#2B303B"), shadow: Color(hex: "#242933"), onAccent: .black),
        .init(id: "coffee", name: "Coffee", background: Color(hex: "#2B211C"), key: Color(hex: "#3E302A"), keyPressed: Color(hex: "#56433A"), specialKey: Color(hex: "#342823"), text: Color(hex: "#F5E9DF"), hint: Color(hex: "#B9A193"), accent: Color(hex: "#D4A373"), strip: Color(hex: "#251C18"), shadow: Color(hex: "#1A1310"), onAccent: .black),
    ]

    static func current(_ s: KeyboardSettings = KeyboardSettings()) -> KeyboardTheme {
        var t: KeyboardTheme
        if s.themeId == "custom" {
            let key = Color(hex: s.customKey)
            t = KeyboardTheme(id: "custom", name: "Custom",
                              background: key.opacity(1).mix(with: .black, 0.45),
                              key: key, keyPressed: key.mix(with: .white, 0.2),
                              specialKey: key.mix(with: .black, 0.2), text: Color(hex: s.customText),
                              hint: Color(hex: s.customText).opacity(0.55), accent: Color(hex: s.customAccent),
                              strip: key.mix(with: .black, 0.5), shadow: key.mix(with: .black, 0.6))
        } else {
            t = presets.first { $0.id == s.themeId } ?? presets[0]
        }
        if let data = try? Data(contentsOf: AppGroup.backgroundImageURL), let img = UIImage(data: data) {
            let o = s.keyOpacity
            t.backgroundImage = img
            t.key = t.key.opacity(o)
            t.specialKey = t.specialKey.opacity(o)
            t.strip = t.strip.opacity(o * 0.8)
        }
        return t
    }
}

extension Color {
    /// Simple sRGB blend, good enough for deriving custom theme shades.
    func mix(with other: Color, _ amount: Double) -> Color {
        let a = UIColor(self), b = UIColor(other)
        var r1: CGFloat = 0, g1: CGFloat = 0, b1: CGFloat = 0, a1: CGFloat = 0
        var r2: CGFloat = 0, g2: CGFloat = 0, b2: CGFloat = 0, a2: CGFloat = 0
        a.getRed(&r1, green: &g1, blue: &b1, alpha: &a1)
        b.getRed(&r2, green: &g2, blue: &b2, alpha: &a2)
        let f = CGFloat(amount)
        return Color(.sRGB, red: Double(r1 + (r2 - r1) * f), green: Double(g1 + (g2 - g1) * f),
                     blue: Double(b1 + (b2 - b1) * f), opacity: Double(a1))
    }
}
