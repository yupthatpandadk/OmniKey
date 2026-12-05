import Foundation

struct Clip: Codable, Identifiable, Equatable {
    var id: UUID = UUID()
    var text: String
    var time: Date = Date()
    var pinned: Bool = false
}

/// Clipboard history + pinned snippets, stored in the App Group so the app can edit pins too.
final class ClipboardStore {
    static let shared = ClipboardStore()
    private let key = "clipboard_items"
    private let maxUnpinned = 50

    var all: [Clip] { load().sorted { $0.time > $1.time } }
    var pinned: [Clip] { all.filter(\.pinned) }

    func add(_ raw: String) {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, text.count < 20_000 else { return }
        var list = load()
        if let i = list.firstIndex(where: { $0.text == text }) {
            list[i].time = Date()
        } else {
            list.append(Clip(text: text))
        }
        let unpinned = list.filter { !$0.pinned }.sorted { $0.time > $1.time }
        if unpinned.count > maxUnpinned {
            let drop = Set(unpinned.dropFirst(maxUnpinned).map(\.id))
            list.removeAll { drop.contains($0.id) }
        }
        save(list)
    }

    func addPinned(_ raw: String) {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        var list = load().filter { $0.text != text }
        list.append(Clip(text: text, pinned: true))
        save(list)
    }

    func togglePin(_ id: UUID) {
        var list = load()
        if let i = list.firstIndex(where: { $0.id == id }) { list[i].pinned.toggle() }
        save(list)
    }

    func delete(_ id: UUID) { save(load().filter { $0.id != id }) }
    func clearUnpinned() { save(load().filter(\.pinned)) }

    private func load() -> [Clip] {
        guard let data = AppGroup.defaults.data(forKey: key) else { return [] }
        return (try? JSONDecoder().decode([Clip].self, from: data)) ?? []
    }
    private func save(_ list: [Clip]) {
        AppGroup.defaults.set(try? JSONEncoder().encode(list), forKey: key)
    }
}
