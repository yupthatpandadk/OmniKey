import SwiftUI

struct KeyBox: Identifiable {
    let id: Int
    let key: KeyDef
    let rect: CGRect
}

/// Handles touches for the whole key area: taps, long-press popups, swipe typing,
/// space-bar cursor sliding and delete repeat.
@MainActor
final class TouchTracker: ObservableObject {
    enum Mode { case none, tap, popup, swipe, cursor, repeatDelete }

    @Published var pressed: Int?
    @Published var mode: Mode = .none
    @Published var popupOptions: [String] = []
    @Published var popupRect: CGRect = .zero
    @Published var popupIndex = 0
    @Published var trail: [CGPoint] = []

    private var start: CGPoint = .zero
    private var lastCursorX: CGFloat = 0
    private var swipeKeys = ""
    private var longPress: DispatchWorkItem?
    private var repeatTimer: Timer?
    private var active = false

    func changed(_ p: CGPoint, boxes: [KeyBox], state: KeyboardState) {
        if !active { begin(p, boxes: boxes, state: state); return }
        guard let idx = pressed, let b = boxes.first(where: { $0.id == idx }) else { return }
        let dist = hypot(p.x - start.x, p.y - start.y)
        switch mode {
        case .tap:
            if b.key.type == .space && abs(p.x - start.x) > 14 {
                cancelTimers(); mode = .cursor; lastCursorX = p.x
            } else if state.settings.swipe && state.layout.isLetters && b.key.type == .char && dist > b.rect.width * 0.75 {
                cancelTimers(); mode = .swipe
            }
        case .cursor:
            let step: CGFloat = 11
            let delta = Int((p.x - lastCursorX) / step)
            if delta != 0 { state.moveCursor(delta); lastCursorX += CGFloat(delta) * step }
        case .popup:
            let cellW = popupRect.width / CGFloat(max(popupOptions.count, 1))
            popupIndex = min(max(Int((p.x - popupRect.minX) / cellW), 0), popupOptions.count - 1)
        case .swipe:
            trail.append(p)
            if let nb = boxes.first(where: { $0.rect.contains(p) }), nb.key.type == .char, !nb.key.label.isEmpty,
               swipeKeys.last.map(String.init) != nb.key.label {
                swipeKeys += nb.key.label
            }
        default: break
        }
    }

    private func begin(_ p: CGPoint, boxes: [KeyBox], state: KeyboardState) {
        active = true
        guard let b = nearest(p, boxes) else { return }
        pressed = b.id; start = p; mode = .tap
        trail = [p]
        swipeKeys = b.key.type == .char ? b.key.label : ""
        state.feedback()
        let work = DispatchWorkItem { [weak self, weak state] in
            Task { @MainActor in
                guard let self, let state else { return }
                self.fireLongPress(b, state: state)
            }
        }
        longPress = work
        DispatchQueue.main.asyncAfter(deadline: .now() + (b.key.type == .delete ? 0.4 : 0.33), execute: work)
    }

    private func fireLongPress(_ b: KeyBox, state: KeyboardState) {
        guard pressed == b.id, mode == .tap else { return }
        if b.key.type == .delete {
            mode = .repeatDelete
            state.deleteWord()
            repeatTimer = Timer.scheduledTimer(withTimeInterval: 0.12, repeats: true) { [weak state] _ in
                Task { @MainActor in state?.deleteWord() }
            }
        } else if !b.key.popup.isEmpty {
            popupOptions = b.key.popup
            let cellW = max(b.rect.width, 34)
            let w = cellW * CGFloat(popupOptions.count)
            var x = b.rect.midX - cellW / 2
            if let maxX = state.controller?.view.bounds.width { x = min(x, maxX - w - 2) }
            x = max(x, 2)
            popupRect = CGRect(x: x, y: max(b.rect.minY - b.rect.height, 0), width: w, height: b.rect.height)
            popupIndex = 0
            mode = .popup
            state.feedback()
        }
    }

    func ended(boxes: [KeyBox], state: KeyboardState) {
        cancelTimers()
        defer { pressed = nil; mode = .none; trail = []; active = false }
        guard let idx = pressed, let b = boxes.first(where: { $0.id == idx }) else { return }
        switch mode {
        case .tap: state.tap(b.key)
        case .popup: if popupOptions.indices.contains(popupIndex) { state.popupChosen(popupOptions[popupIndex]) }
        case .swipe: swipeKeys.count >= 2 ? state.swiped(swipeKeys) : state.tap(b.key)
        default: break
        }
    }

    private func cancelTimers() {
        longPress?.cancel(); longPress = nil
        repeatTimer?.invalidate(); repeatTimer = nil
    }

    private func nearest(_ p: CGPoint, _ boxes: [KeyBox]) -> KeyBox? {
        let real = boxes.filter { $0.key.type != .spacer }
        if let hit = real.first(where: { $0.rect.contains(p) }) { return hit }
        return real.min { d($0.rect, p) < d($1.rect, p) }
    }

    private func d(_ r: CGRect, _ p: CGPoint) -> CGFloat {
        let dx = max(0, max(r.minX - p.x, p.x - r.maxX)), dy = max(0, max(r.minY - p.y, p.y - r.maxY))
        return dx * dx + dy * dy
    }
}

@MainActor
struct KeysView: View {
    @ObservedObject var state: KeyboardState
    @StateObject private var touch = TouchTracker()

    var body: some View {
        GeometryReader { geo in
            let boxes = layoutBoxes(width: geo.size.width)
            ZStack(alignment: .topLeading) {
                ForEach(boxes) { b in
                    if b.key.type != .spacer {
                        KeyCap(key: b.key, state: state, pressed: touch.pressed == b.id && touch.mode != .swipe)
                            .frame(width: b.rect.width - 6, height: b.rect.height - 8)
                            .position(x: b.rect.midX, y: b.rect.midY)
                    }
                }
                if touch.mode == .swipe, touch.trail.count > 1 {
                    Path { path in path.addLines(touch.trail) }
                        .stroke(state.theme.accent.opacity(0.8), style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round))
                        .allowsHitTesting(false)
                }
                if touch.mode == .popup { popup }
            }
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0, coordinateSpace: .local)
                    .onChanged { touch.changed($0.location, boxes: boxes, state: state) }
                    .onEnded { _ in touch.ended(boxes: boxes, state: state) }
            )
        }
        .frame(height: CGFloat(state.layout.rows.count) * state.keyHeight + 8)
    }

    private var popup: some View {
        HStack(spacing: 0) {
            ForEach(Array(touch.popupOptions.enumerated()), id: \.offset) { i, s in
                Text(state.shift != .off ? s.uppercased() : s)
                    .font(.system(size: 22))
                    .foregroundColor(i == touch.popupIndex ? state.theme.onAccent : state.theme.text)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(RoundedRectangle(cornerRadius: 8).fill(i == touch.popupIndex ? state.theme.accent : .clear).padding(3))
            }
        }
        .frame(width: touch.popupRect.width, height: touch.popupRect.height)
        .background(RoundedRectangle(cornerRadius: 10).fill(state.theme.specialKey).shadow(radius: 3))
        .position(x: touch.popupRect.midX, y: touch.popupRect.midY)
    }

    private func layoutBoxes(width full: CGFloat) -> [KeyBox] {
        let area = state.oneHanded == "off" ? full : full * 0.82
        let originX: CGFloat = state.oneHanded == "right" ? full - area : 0
        let maxUnits = state.layout.rows.map { $0.reduce(0) { $0 + $1.width } }.max() ?? 10
        let unit = area / CGFloat(maxUnits)
        var out: [KeyBox] = []
        var id = 0
        for (r, row) in state.layout.rows.enumerated() {
            let rowUnits = row.reduce(0) { $0 + $1.width }
            var x = originX + (area - CGFloat(rowUnits) * unit) / 2
            let y = 4 + CGFloat(r) * state.keyHeight
            for key in row {
                let w = CGFloat(key.width) * unit
                out.append(KeyBox(id: id, key: key, rect: CGRect(x: x, y: y, width: w, height: state.keyHeight)))
                x += w; id += 1
            }
        }
        return out
    }
}

@MainActor
struct KeyCap: View {
    let key: KeyDef
    @ObservedObject var state: KeyboardState
    let pressed: Bool

    var body: some View {
        let t = state.theme
        ZStack(alignment: .topTrailing) {
            RoundedRectangle(cornerRadius: 7)
                .fill(fill(t))
                .shadow(color: t.shadow, radius: 0, x: 0, y: 1.5)
            Text(label)
                .font(.system(size: fontSize, weight: key.type == .enter ? .semibold : .regular))
                .foregroundColor(textColor(t))
                .minimumScaleFactor(0.5)
                .lineLimit(1)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            if settingsHints, let h = key.hint {
                Text(h).font(.system(size: 10)).foregroundColor(t.hint).padding(.top, 3).padding(.trailing, 5)
            }
        }
        .overlay(alignment: .top) {
            if pressed && key.type == .char && !key.label.isEmpty {
                // Pop-up preview of the letter above your finger
                Text(label)
                    .font(.system(size: 30))
                    .foregroundColor(t.text)
                    .frame(width: 48, height: 54)
                    .background(RoundedRectangle(cornerRadius: 10).fill(t.keyPressed).shadow(radius: 2))
                    .offset(y: -56)
                    .allowsHitTesting(false)
            }
        }
    }

    private var settingsHints: Bool { true }

    private var label: String {
        switch key.type {
        case .char: return state.shift != .off && state.layout.isLetters ? key.label.uppercased() : key.label
        case .space: return state.spaceLabel
        case .enter: return state.internalInput != nil ? "Done" : state.returnLabel
        case .shift: return state.shift == .locked ? "⇪" : "⇧"
        default: return key.label
        }
    }

    private var fontSize: CGFloat {
        switch key.type {
        case .char: return 23
        case .space, .enter, .symbols, .letters, .moreSymbols: return 15
        default: return 20
        }
    }

    private func fill(_ t: KeyboardTheme) -> Color {
        if key.type == .enter { return pressed ? t.accent.opacity(0.7) : t.accent }
        if key.type == .shift && state.shift != .off { return t.accent.opacity(0.55) }
        if pressed { return t.keyPressed }
        return key.type == .char || key.type == .space ? t.key : t.specialKey
    }

    private func textColor(_ t: KeyboardTheme) -> Color {
        if key.type == .enter { return t.onAccent }
        if key.type == .space { return t.hint }
        return t.text
    }
}
