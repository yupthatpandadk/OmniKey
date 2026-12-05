import SwiftUI
import PhotosUI

@main
struct OmniKeyApp: App {
    var body: some Scene {
        WindowGroup { ContentView() }
    }
}

struct ContentView: View {
    private static let store = AppGroup.defaults

    @AppStorage(K.languages, store: ContentView.store) private var languages = "en,da"
    @AppStorage(K.autocorrect, store: ContentView.store) private var autocorrect = true
    @AppStorage(K.swipe, store: ContentView.store) private var swipe = true
    @AppStorage(K.autocap, store: ContentView.store) private var autocap = true
    @AppStorage(K.doubleSpace, store: ContentView.store) private var doubleSpace = true
    @AppStorage(K.learn, store: ContentView.store) private var learn = true
    @AppStorage(K.numberRow, store: ContentView.store) private var numberRow = true
    @AppStorage(K.haptics, store: ContentView.store) private var haptics = true
    @AppStorage(K.sound, store: ContentView.store) private var sound = true
    @AppStorage(K.keyHeight, store: ContentView.store) private var keyHeight = 100
    @AppStorage(K.theme, store: ContentView.store) private var theme = "midnight"
    @AppStorage(K.keyOpacity, store: ContentView.store) private var keyOpacity = 70
    @AppStorage(K.customKey, store: ContentView.store) private var customKey = "#2A2F3A"
    @AppStorage(K.customText, store: ContentView.store) private var customText = "#FFFFFF"
    @AppStorage(K.customAccent, store: ContentView.store) private var customAccent = "#7C5CFF"
    @AppStorage(K.clipboardHistory, store: ContentView.store) private var clipboardHistory = true
    @AppStorage(K.aiProvider, store: ContentView.store) private var aiProvider = "ollama"
    @AppStorage(K.aiURL, store: ContentView.store) private var aiURL = ""
    @AppStorage(K.aiModel, store: ContentView.store) private var aiModel = "llama3.1"
    @AppStorage(K.aiKey, store: ContentView.store) private var aiKey = ""
    @AppStorage(K.giphyKey, store: ContentView.store) private var giphyKey = ""
    @AppStorage(K.gifRating, store: ContentView.store) private var gifRating = "pg-13"

    @State private var backgroundItem: PhotosPickerItem?
    @State private var stickerItems: [PhotosPickerItem] = []
    @State private var message: String?
    @State private var tryText = ""
    @State private var newPin = ""
    @State private var pins: [Clip] = ClipboardStore.shared.pinned

    private let colors: [(String, String)] = [
        ("Graphite", "#2A2F3A"), ("Black", "#000000"), ("White", "#FFFFFF"), ("Purple", "#7C5CFF"), ("Blue", "#2563EB"),
        ("Cyan", "#22D3EE"), ("Green", "#22C55E"), ("Yellow", "#FACC15"), ("Orange", "#F97316"), ("Red", "#EF4444"),
        ("Pink", "#EC4899"), ("Brown", "#8B5E3C"),
    ]

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Set up in 3 steps").font(.headline)
                        Text("1. Open Settings → General → Keyboard → Keyboards → Add New Keyboard → OmniKey.")
                        Text("2. Tap OmniKey there and turn on **Allow Full Access** (needed for AI, GIFs, clipboard and haptics).")
                        Text("3. In any app, hold 🌐 and pick OmniKey.")
                    }.font(.subheadline)
                    Button("Open Settings") {
                        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                    }
                    TextField("Try the keyboard here…", text: $tryText)
                }

                Section("Typing") {
                    Toggle("English", isOn: langBinding("en"))
                    Toggle("Dansk", isOn: langBinding("da"))
                    Toggle("Autocorrect", isOn: $autocorrect)
                    Toggle("Swipe typing", isOn: $swipe)
                    Toggle("Auto-capitalisation", isOn: $autocap)
                    Toggle("Double-space full stop", isOn: $doubleSpace)
                    Toggle("Learn new words", isOn: $learn)
                    Toggle("Number row", isOn: $numberRow)
                    Button("Forget learned words", role: .destructive) {
                        ["en", "da"].forEach { AppGroup.defaults.removeObject(forKey: "user_words_\($0)") }
                        message = "Learned words forgotten."
                    }
                }

                Section("Look") {
                    Picker("Theme", selection: $theme) {
                        ForEach(KeyboardTheme.presets) { Text($0.name).tag($0.id) }
                        Text("Custom").tag("custom")
                    }
                    ThemePreview(theme: KeyboardTheme.presets.first { $0.id == theme } ?? KeyboardTheme.current())
                    if theme == "custom" {
                        colorPicker("Key colour", $customKey)
                        colorPicker("Letter colour", $customText)
                        colorPicker("Accent colour", $customAccent)
                    }
                    PhotosPicker("Background picture…", selection: $backgroundItem, matching: .images)
                    Button("Remove background picture", role: .destructive) {
                        try? FileManager.default.removeItem(at: AppGroup.backgroundImageURL)
                        message = "Background removed."
                    }
                    Stepper("Key see-through: \(keyOpacity)%", value: $keyOpacity, in: 0...100, step: 10)
                    Stepper("Keyboard height: \(keyHeight)%", value: $keyHeight, in: 70...140, step: 5)
                }

                Section("Feel") {
                    Toggle("Haptics (needs Full Access)", isOn: $haptics)
                    Toggle("Key click sound", isOn: $sound)
                }

                Section {
                    Toggle("Clipboard history", isOn: $clipboardHistory)
                    ForEach(pins) { pin in
                        Text(pin.text).lineLimit(2)
                            .swipeActions { Button("Remove", role: .destructive) { ClipboardStore.shared.delete(pin.id); pins = ClipboardStore.shared.pinned } }
                    }
                    HStack {
                        TextField("New pinned text", text: $newPin)
                        Button("Pin") { ClipboardStore.shared.addPinned(newPin); newPin = ""; pins = ClipboardStore.shared.pinned }
                            .disabled(newPin.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                } header: { Text("Clipboard & pins") } footer: { Text("Pinned texts show in the keyboard's 📋 panel. Swipe left to remove.") }

                Section {
                    Picker("AI type", selection: $aiProvider) {
                        Text("Ollama (your own server)").tag("ollama")
                        Text("OpenAI-compatible API").tag("openai")
                    }
                    TextField("Server address, e.g. http://192.168.1.20:11434", text: $aiURL)
                        .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("Model", text: $aiModel).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField("API key (optional)", text: $aiKey)
                    Button("Test AI connection") { Task { await testAI() } }
                } header: { Text("AI & translate") }

                Section {
                    SecureField("GIPHY API key", text: $giphyKey)
                    Picker("Content rating", selection: $gifRating) {
                        Text("Everyone (G)").tag("g"); Text("PG").tag("pg"); Text("PG-13").tag("pg-13"); Text("R").tag("r")
                    }
                    PhotosPicker("Add my own stickers…", selection: $stickerItems, maxSelectionCount: 30, matching: .images)
                    Button("Remove my stickers", role: .destructive) {
                        let files = (try? FileManager.default.contentsOfDirectory(at: AppGroup.stickersDir, includingPropertiesForKeys: nil)) ?? []
                        files.forEach { try? FileManager.default.removeItem(at: $0) }
                        message = "Stickers removed."
                    }
                } header: { Text("GIFs & stickers") } footer: { Text("Get a free key at developers.giphy.com. On iPhone, GIFs and stickers are copied — then paste them into your chat.") }
            }
            .navigationTitle("⌨️ OmniKey")
            .alert(message ?? "", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
                Button("OK", role: .cancel) {}
            }
            .onChange(of: backgroundItem) { item in Task { await saveBackground(item) } }
            .onChange(of: stickerItems) { items in Task { await importStickers(items) } }
        }
    }

    private func langBinding(_ code: String) -> Binding<Bool> {
        Binding(
            get: { languages.split(separator: ",").contains(Substring(code)) },
            set: { on in
                var set = languages.split(separator: ",").map(String.init).filter { $0 != code }
                if on { set.append(code) }
                if set.isEmpty { set = ["en"] }
                languages = set.sorted().joined(separator: ",")
            }
        )
    }

    private func colorPicker(_ title: String, _ value: Binding<String>) -> some View {
        Picker(title, selection: value) {
            ForEach(colors.indices, id: \.self) { i in
                HStack { Circle().fill(Color(hex: colors[i].1)).frame(width: 14, height: 14); Text(colors[i].0) }.tag(colors[i].1)
            }
        }
    }

    private func saveBackground(_ item: PhotosPickerItem?) async {
        guard let item, let data = try? await item.loadTransferable(type: Data.self), let img = UIImage(data: data) else { return }
        let scaled = img.scaled(maxSide: 1200)
        do {
            try scaled.jpegData(compressionQuality: 0.85)?.write(to: AppGroup.backgroundImageURL)
            message = "Background set 🎉"
        } catch { message = "Couldn't save that picture." }
    }

    private func importStickers(_ items: [PhotosPickerItem]) async {
        guard !items.isEmpty else { return }
        var count = 0
        for item in items {
            guard let data = try? await item.loadTransferable(type: Data.self), let img = UIImage(data: data),
                  let png = img.scaled(maxSide: 512).pngData() else { continue }
            let url = AppGroup.stickersDir.appendingPathComponent("sticker_\(UUID().uuidString).png")
            if (try? png.write(to: url)) != nil { count += 1 }
        }
        stickerItems = []
        message = "Added \(count) sticker(s). Find them under GIF → My stickers."
    }

    private func testAI() async {
        do {
            let r = try await AIClient().run(.fix, text: "this are a test of the keybord")
            message = "✅ Works! Got: \(r)"
        } catch {
            message = "⚠️ \(error.localizedDescription)"
        }
    }
}

struct ThemePreview: View {
    let theme: KeyboardTheme
    var body: some View {
        HStack(spacing: 4) {
            ForEach(["Q", "W", "E", "R", "T"], id: \.self) { k in
                Text(k).foregroundColor(theme.text).frame(maxWidth: .infinity, minHeight: 34)
                    .background(RoundedRectangle(cornerRadius: 6).fill(theme.key))
            }
            Text("Go").foregroundColor(theme.onAccent).frame(maxWidth: .infinity, minHeight: 34)
                .background(RoundedRectangle(cornerRadius: 6).fill(theme.accent))
        }
        .padding(8)
        .background(RoundedRectangle(cornerRadius: 10).fill(theme.background))
        .listRowInsets(EdgeInsets())
    }
}

extension UIImage {
    func scaled(maxSide: CGFloat) -> UIImage {
        let scale = min(1, maxSide / max(size.width, size.height))
        guard scale < 1 else { return self }
        let newSize = CGSize(width: size.width * scale, height: size.height * scale)
        return UIGraphicsImageRenderer(size: newSize).image { _ in draw(in: CGRect(origin: .zero, size: newSize)) }
    }
}
