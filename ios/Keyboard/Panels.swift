import SwiftUI
import UIKit

// MARK: - Shared bits

@MainActor
struct PanelBottomBar: View {
    @ObservedObject var state: KeyboardState
    var extra: [(String, () -> Void)] = []
    var showDelete = true

    var body: some View {
        HStack(spacing: 6) {
            barButton("ABC") { state.feedback(); state.closePanel() }
            ForEach(Array(extra.enumerated()), id: \.offset) { _, item in
                barButton(item.0) { state.feedback(); item.1() }
            }
            if showDelete { barButton("⌫") { state.feedback(); state.delete() } }
        }
        .frame(height: 42)
        .padding(.horizontal, 6)
        .padding(.bottom, 4)
    }

    private func barButton(_ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.system(size: 15, weight: .medium))
                .foregroundColor(state.theme.text)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(RoundedRectangle(cornerRadius: 8).fill(state.theme.specialKey))
        }
        .buttonStyle(.plain)
    }
}

struct Chip: View {
    let label: String
    var selected = false
    let theme: KeyboardTheme
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(label)
                .font(.system(size: 14))
                .lineLimit(1)
                .foregroundColor(selected ? theme.onAccent : theme.text)
                .padding(.horizontal, 12).padding(.vertical, 7)
                .background(Capsule().fill(selected ? theme.accent : theme.key))
        }
        .buttonStyle(.plain)
    }
}

struct EmptyMessage: View {
    let text: String
    let theme: KeyboardTheme
    var body: some View {
        Text(text).font(.system(size: 14)).foregroundColor(theme.hint).multilineTextAlignment(.center)
            .padding(24).frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

// MARK: - Emoji

@MainActor
struct EmojiPanel: View {
    @ObservedObject var state: KeyboardState
    @AppStorage("emoji_category") private var category = "Smileys"
    @State private var query: String?

    private var recents: [String] {
        (AppGroup.defaults.string(forKey: "emoji_recent") ?? "").split(separator: "\u{1}").map(String.init)
    }

    private var items: [String] {
        if let q = query?.lowercased(), !q.isEmpty {
            let words = q.split(separator: " ").map(String.init)
            return EmojiData.keywords.filter { kw in words.allSatisfy { kw.words.contains($0) } }.map { $0.emoji }
        }
        if category == "Recent" { return recents }
        return EmojiData.emoji[category] ?? []
    }

    var body: some View {
        VStack(spacing: 0) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 4) {
                    ForEach(Array(([("🕘", "Recent")] + EmojiData.categories.map { ($0.icon, $0.name) }).enumerated()), id: \.offset) { _, tab in
                        Button { state.feedback(); query = nil; category = tab.1 } label: {
                            Text(tab.0).font(.system(size: 22)).padding(6)
                                .background(RoundedRectangle(cornerRadius: 8).fill(query == nil && category == tab.1 ? state.theme.keyPressed : .clear))
                        }.buttonStyle(.plain)
                    }
                }.padding(.horizontal, 6)
            }.frame(height: 42)
            if let q = query { Text("Results for “\(q)”").font(.caption).foregroundColor(state.theme.hint) }
            if items.isEmpty {
                EmptyMessage(text: category == "Recent" && query == nil ? "Emoji you use will show up here" : "No emoji found", theme: state.theme)
            } else {
                ScrollView {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: 8), spacing: 2) {
                        ForEach(items, id: \.self) { e in
                            Button { send(e) } label: {
                                Text(e).font(.system(size: 28)).frame(maxWidth: .infinity, minHeight: 42)
                            }.buttonStyle(.plain)
                        }
                    }.padding(.horizontal, 4)
                }
            }
            PanelBottomBar(state: state, extra: [
                ("🔍 Search", { state.askText("Search emoji (e.g. heart, party)") { q in query = q.isEmpty ? nil : q } }),
                ("␣", { state.insert(" ") }),
            ])
        }
    }

    private func send(_ e: String) {
        state.feedback()
        state.insert(e)
        let list = ([e] + recents.filter { $0 != e }).prefix(40)
        AppGroup.defaults.set(list.joined(separator: "\u{1}"), forKey: "emoji_recent")
    }
}

// MARK: - GIFs & stickers

struct GifItem: Codable, Identifiable, Hashable {
    var id: String { (send ?? file ?? preview ?? UUID().uuidString) }
    var preview: String?
    var send: String?
    var file: String?
    var sticker: Bool
}

@MainActor
struct GifPanel: View {
    @ObservedObject var state: KeyboardState
    @State private var tab = "gifs"
    @State private var query: String?
    @State private var items: [GifItem] = []
    @State private var message: String?
    @State private var loading = false

    var body: some View {
        VStack(spacing: 0) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(Array([("gifs", "GIFs"), ("stickers", "Stickers"), ("mine", "My stickers"), ("pinned", "📌 Pinned")].enumerated()), id: \.offset) { _, tabInfo in
                        Chip(label: tabInfo.1, selected: tab == tabInfo.0, theme: state.theme) { state.feedback(); tab = tabInfo.0; Task { await load() } }
                    }
                }.padding(6)
            }
            if let q = query, tab == "gifs" || tab == "stickers" {
                Text("Results for “\(q)”").font(.caption).foregroundColor(state.theme.hint)
            }
            ZStack {
                ScrollView {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 3), spacing: 4) {
                        ForEach(items) { item in
                            thumb(item)
                                .frame(height: 90)
                                .frame(maxWidth: .infinity)
                                .background(RoundedRectangle(cornerRadius: 6).fill(state.theme.key))
                                .clipShape(RoundedRectangle(cornerRadius: 6))
                                .onTapGesture { Task { await send(item) } }
                                .onLongPressGesture { togglePin(item) }
                        }
                    }.padding(.horizontal, 4)
                }
                if loading { ProgressView() }
                if let m = message { EmptyMessage(text: m, theme: state.theme) }
            }
            PanelBottomBar(state: state, extra: [
                ("🔍 Search", {
                    state.askText(tab == "stickers" ? "Search stickers" : "Search GIFs", initial: query ?? "") { q in
                        query = q.isEmpty ? nil : q
                        if tab != "stickers" { tab = "gifs" }
                        Task { await load() }
                    }
                }),
                ("🔥 Trending", { query = nil; Task { await load() } }),
            ], showDelete: false)
        }
        .task { await load() }
    }

    @ViewBuilder private func thumb(_ item: GifItem) -> some View {
        if let f = item.file, let img = UIImage(contentsOfFile: f) {
            Image(uiImage: img).resizable().scaledToFit()
        } else if let p = item.preview, let url = URL(string: p) {
            AsyncImage(url: url) { img in
                img.resizable().aspectRatio(contentMode: item.sticker ? .fit : .fill)
            } placeholder: { Color.clear }
        } else { Color.clear }
    }

    private func load() async {
        message = nil; items = []
        switch tab {
        case "mine":
            let files = (try? FileManager.default.contentsOfDirectory(at: AppGroup.stickersDir, includingPropertiesForKeys: nil)) ?? []
            items = files.map { GifItem(preview: nil, send: nil, file: $0.path, sticker: true) }
            if items.isEmpty { message = "Add your own stickers in the OmniKey app." }
        case "pinned":
            items = pinned()
            if items.isEmpty { message = "Long-press any GIF or sticker to pin it here." }
        default:
            guard state.hasFullAccess else { message = "Turn on Full Access for OmniKey to load GIFs:\nSettings → General → Keyboard → Keyboards → OmniKey."; return }
            let key = state.settings.giphyKey
            guard !key.isEmpty else { message = "Add a free GIPHY API key in the OmniKey app to search GIFs and stickers."; return }
            loading = true
            defer { loading = false }
            do { items = try await fetch(key: key) ; if items.isEmpty { message = "Nothing found." } }
            catch { message = "Couldn't load from GIPHY. Check your connection and API key." }
        }
    }

    private func fetch(key: String) async throws -> [GifItem] {
        let kind = tab == "stickers" ? "stickers" : "gifs"
        let rating = state.settings.gifRating
        var comps = URLComponents(string: "https://api.giphy.com/v1/\(kind)/\(query == nil ? "trending" : "search")")!
        comps.queryItems = [.init(name: "api_key", value: key), .init(name: "limit", value: "30"), .init(name: "rating", value: rating)]
        if let q = query { comps.queryItems?.append(.init(name: "q", value: q)) }
        let (data, _) = try await URLSession.shared.data(from: comps.url!)
        let json = try JSONSerialization.jsonObject(with: data) as? [String: Any]
        let list = json?["data"] as? [[String: Any]] ?? []
        return list.compactMap { obj in
            guard let images = obj["images"] as? [String: Any] else { return nil }
            // Still previews keep the keyboard well under iOS's memory limit.
            let preview = (images["fixed_width_still"] as? [String: Any])?["url"] as? String
            let send = ((images["downsized"] as? [String: Any]) ?? (images["original"] as? [String: Any]))?["url"] as? String
            guard let preview, let send else { return nil }
            return GifItem(preview: preview, send: send, file: nil, sticker: kind == "stickers")
        }
    }

    private func send(_ item: GifItem) async {
        state.feedback()
        guard state.hasFullAccess else { state.show("Turn on Full Access to share GIFs"); return }
        do {
            if let f = item.file {
                let data = try Data(contentsOf: URL(fileURLWithPath: f))
                UIPasteboard.general.setData(data, forPasteboardType: "public.png")
            } else if let s = item.send, let url = URL(string: s) {
                state.show("Getting it…")
                let (data, _) = try await URLSession.shared.data(from: url)
                UIPasteboard.general.setData(data, forPasteboardType: "com.compuserve.gif")
            }
            AppGroup.defaults.set(UIPasteboard.general.changeCount, forKey: "pasteboard_change_count")
            state.show("Copied! Long-press the text box and tap Paste")
        } catch {
            state.show("Couldn't get it. Check your connection.")
        }
    }

    private func pinned() -> [GifItem] {
        guard let data = AppGroup.defaults.data(forKey: "pinned_gifs"),
              let list = try? JSONDecoder().decode([GifItem].self, from: data) else { return [] }
        return list.filter { $0.file == nil || FileManager.default.fileExists(atPath: $0.file!) }
    }

    private func togglePin(_ item: GifItem) {
        var list = pinned()
        if let i = list.firstIndex(where: { $0.id == item.id }) { list.remove(at: i); state.show("Unpinned") }
        else { list.insert(item, at: 0); state.show("📌 Pinned") }
        AppGroup.defaults.set(try? JSONEncoder().encode(list), forKey: "pinned_gifs")
        if tab == "pinned" { items = list }
    }
}

// MARK: - Clipboard

@MainActor
struct ClipboardPanel: View {
    @ObservedObject var state: KeyboardState
    @State private var pinnedOnly = false
    @State private var refresh = 0

    var body: some View {
        let items = pinnedOnly ? ClipboardStore.shared.pinned : ClipboardStore.shared.all
        VStack(spacing: 0) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    Chip(label: "📋 All", selected: !pinnedOnly, theme: state.theme) { pinnedOnly = false }
                    Chip(label: "📌 Pinned", selected: pinnedOnly, theme: state.theme) { pinnedOnly = true }
                    Chip(label: "＋ New pin", theme: state.theme) {
                        state.askText("Text to pin (address, email, reply…)") { t in
                            if !t.isEmpty { ClipboardStore.shared.addPinned(t); pinnedOnly = true }
                        }
                    }
                    Chip(label: "🧹 Clear", theme: state.theme) { ClipboardStore.shared.clearUnpinned(); refresh += 1 }
                }.padding(6)
            }
            Group {
                if !state.hasFullAccess && !pinnedOnly {
                    EmptyMessage(text: "Clipboard history needs Full Access:\nSettings → General → Keyboard → Keyboards → OmniKey. Pinned items work without it.", theme: state.theme)
                } else if items.isEmpty {
                    EmptyMessage(text: pinnedOnly ? "Pin things you paste often. They stay here forever." : "Things you copy will show up here.", theme: state.theme)
                } else {
                    ScrollView {
                        LazyVStack(spacing: 6) {
                            ForEach(items) { clip in row(clip) }
                        }.padding(.horizontal, 6)
                    }
                }
            }
            .id(refresh)
            .frame(maxHeight: .infinity)
            PanelBottomBar(state: state)
        }
    }

    private func row(_ clip: Clip) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(clip.text).font(.system(size: 15)).foregroundColor(state.theme.text).lineLimit(3)
                Text((clip.pinned ? "📌 " : "") + clip.time.formatted(.relative(presentation: .named)))
                    .font(.system(size: 11)).foregroundColor(state.theme.hint)
            }
            Spacer()
            Button { ClipboardStore.shared.togglePin(clip.id); refresh += 1 } label: { Text(clip.pinned ? "📍" : "📌").font(.system(size: 18)).padding(8) }
                .buttonStyle(.plain)
            Button { ClipboardStore.shared.delete(clip.id); refresh += 1 } label: { Text("🗑").font(.system(size: 18)).padding(8) }
                .buttonStyle(.plain)
        }
        .padding(.leading, 12).padding(.vertical, 6)
        .background(RoundedRectangle(cornerRadius: 10).fill(state.theme.key))
        .contentShape(Rectangle())
        .onTapGesture { state.feedback(); state.insert(clip.text) }
    }
}

// MARK: - Tools

@MainActor
struct ToolsPanel: View {
    @ObservedObject var state: KeyboardState

    var body: some View {
        let rows: [[(String, () -> Void)]] = [
            [("⇤ Start", { state.moveToStart() }), ("◀ word", { state.moveWord(left: true) }), ("word ▶", { state.moveWord(left: false) }), ("End ⇥", { state.moveToEnd() })],
            [("◀", { state.moveCursor(-1) }), ("▶", { state.moveCursor(1) }), ("⌫ word", { state.deleteWord() }), ("Paste", { paste() })],
            [("Copy all", { copyAll() }), (oneHandedLabel, { cycleOneHanded() }), (state.settings.numberRow ? "Numbers ✓" : "Numbers", { toggleNumbers() })],
        ]
        VStack(spacing: 6) {
            ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                HStack(spacing: 6) {
                    ForEach(Array(row.enumerated()), id: \.offset) { _, item in
                        Button { state.feedback(); item.1() } label: {
                            Text(item.0).font(.system(size: 15)).foregroundColor(state.theme.text)
                                .frame(maxWidth: .infinity, maxHeight: .infinity)
                                .background(RoundedRectangle(cornerRadius: 8).fill(state.theme.specialKey))
                        }.buttonStyle(.plain)
                    }
                }
            }
            PanelBottomBar(state: state).padding(.horizontal, -6)
        }
        .padding(.horizontal, 6).padding(.top, 6)
    }

    private var oneHandedLabel: String {
        switch state.oneHanded { case "left": return "One-hand ◧"; case "right": return "One-hand ◨"; default: return "One-hand off" }
    }

    private func cycleOneHanded() {
        let next = state.oneHanded == "off" ? "left" : state.oneHanded == "left" ? "right" : "off"
        state.settings.oneHanded = next
        state.oneHanded = next
    }

    private func toggleNumbers() {
        AppGroup.defaults.set(!state.settings.numberRow, forKey: K.numberRow)
        state.reload()
        state.panel = .tools
    }

    private func paste() {
        guard state.hasFullAccess else { state.show("Turn on Full Access to paste from here"); return }
        if let s = UIPasteboard.general.string { state.insert(s) }
    }

    private func copyAll() {
        let text = state.fieldText().text
        guard !text.isEmpty else { return }
        state.copy(text)
        state.show("Copied")
    }
}

// MARK: - AI & Translate

@MainActor
struct AIPanel: View {
    @ObservedObject var state: KeyboardState
    let translate: Bool
    @State private var result: String?
    @State private var error: String?
    @State private var running = false
    @State private var selectionOnly = false
    @State private var task: Task<Void, Never>?

    private var client: AIClient { AIClient(settings: state.settings) }

    var body: some View {
        VStack(spacing: 0) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    if translate {
                        ForEach(AIClient.languages, id: \.self) { lang in
                            Chip(label: lang, selected: lang == state.settings.translateTarget, theme: state.theme) {
                                state.settings.translateTarget = lang
                                start { try await client.translate($0, to: lang) }
                            }
                        }
                    } else {
                        Chip(label: "💡 Ask AI…", theme: state.theme) {
                            state.askText("Tell the AI what to write or change") { prompt in
                                if !prompt.isEmpty { start(allowEmpty: true) { try await client.custom(prompt, text: $0) } }
                            }
                        }
                        ForEach(AIClient.Action.allCases) { action in
                            Chip(label: action.rawValue, theme: state.theme) { start { try await client.run(action, text: $0) } }
                        }
                    }
                }.padding(6)
            }
            ScrollView {
                Group {
                    if !client.isConfigured {
                        Text("Connect your AI first: open the OmniKey app → AI, and enter your server (for example your Ollama server http://your-server:11434) and model.\nFull Access must be on.")
                            .foregroundColor(state.theme.hint)
                    } else if running {
                        HStack { ProgressView(); Text(translate ? "Translating…" : "Thinking…").foregroundColor(state.theme.hint) }
                    } else if let e = error {
                        Text("⚠️ \(e)").foregroundColor(state.theme.hint)
                    } else if let r = result {
                        Text(r).foregroundColor(state.theme.text)
                    } else {
                        Text(translate ? "Pick a language to translate your text into." : "Pick an action for your text, or tap 💡 Ask AI to have it write something new.")
                            .foregroundColor(state.theme.hint)
                    }
                }
                .font(.system(size: 15))
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
            }
            .background(RoundedRectangle(cornerRadius: 12).fill(state.theme.key))
            .padding(.horizontal, 8).padding(.bottom, 4)
            if let r = result, !running {
                PanelBottomBar(state: state, extra: [
                    ("✓ Replace", { state.replaceField(with: r, selection: selectionOnly); result = nil; state.closePanel() }),
                    ("＋ Insert", { state.insert(r); result = nil; state.closePanel() }),
                    ("⧉ Copy", { state.copy(r); state.show("Copied") }),
                ], showDelete: false)
            } else {
                PanelBottomBar(state: state, showDelete: false)
            }
        }
        .onDisappear { task?.cancel() }
    }

    private func start(allowEmpty: Bool = false, _ call: @escaping (String) async throws -> String) {
        state.feedback()
        guard state.hasFullAccess else { error = "Turn on Full Access for OmniKey so it can reach your AI server."; return }
        guard client.isConfigured else { return }
        let (text, sel) = state.fieldText()
        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !allowEmpty {
            error = "Type or select some text first."; result = nil; return
        }
        selectionOnly = sel
        running = true; error = nil; result = nil
        task?.cancel()
        task = Task {
            do {
                let r = try await call(text)
                result = r.isEmpty ? nil : r
                if r.isEmpty { error = "The AI sent back an empty answer." }
            } catch {
                if !(error is CancellationError) { self.error = error.localizedDescription }
            }
            running = false
        }
    }
}
