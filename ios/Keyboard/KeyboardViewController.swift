import SwiftUI
import UIKit

/// Lets the keyboard play the system key click.
final class ClickInputView: UIInputView, UIInputViewAudioFeedback {
    var enableInputClicksWhenVisible: Bool { true }
}

final class KeyboardViewController: UIInputViewController {
    private var state: KeyboardState!
    private var host: UIHostingController<KeyboardRootView>!
    private var heightConstraint: NSLayoutConstraint?

    override func loadView() {
        let v = ClickInputView(frame: .zero, inputViewStyle: .keyboard)
        v.allowsSelfSizing = true
        inputView = v
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        state = KeyboardState()
        state.controller = self
        host = UIHostingController(rootView: KeyboardRootView(state: state))
        host.view.backgroundColor = .clear
        host.view.translatesAutoresizingMaskIntoConstraints = false
        addChild(host)
        view.addSubview(host.view)
        NSLayoutConstraint.activate([
            host.view.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            host.view.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            host.view.topAnchor.constraint(equalTo: view.topAnchor),
            host.view.bottomAnchor.constraint(equalTo: view.bottomAnchor),
        ])
        host.didMove(toParent: self)
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        state.reload()
        state.captureClipboard()
        updateHeight()
    }

    override func viewWillLayoutSubviews() {
        super.viewWillLayoutSubviews()
        updateHeight()
    }

    private func updateHeight() {
        let h = 46 + state.keysHeight
        if let c = heightConstraint {
            if c.constant != h { c.constant = h }
        } else {
            let c = view.heightAnchor.constraint(equalToConstant: h)
            c.priority = UILayoutPriority(999)
            c.isActive = true
            heightConstraint = c
        }
    }

    override func textDidChange(_ textInput: UITextInput?) {
        super.textDidChange(textInput)
        state.updateShift()
        state.updateSuggestions()
    }
}

@MainActor
struct KeyboardRootView: View {
    @ObservedObject var state: KeyboardState

    var body: some View {
        ZStack(alignment: .top) {
            background
            VStack(spacing: 0) {
                StripView(state: state)
                if let p = state.panel {
                    panelView(p)
                        .frame(height: state.keysHeight)
                        .background(state.theme.background.opacity(state.theme.backgroundImage == nil ? 1 : 0.92))
                } else {
                    KeysView(state: state)
                }
            }
            if let toast = state.toast {
                Text(toast)
                    .font(.system(size: 14, weight: .medium))
                    .foregroundColor(state.theme.onAccent)
                    .padding(.horizontal, 14).padding(.vertical, 8)
                    .background(Capsule().fill(state.theme.accent))
                    .padding(.top, 52)
                    .transition(.opacity)
                    .allowsHitTesting(false)
            }
        }
    }

    @ViewBuilder private var background: some View {
        if let img = state.theme.backgroundImage {
            GeometryReader { geo in
                Image(uiImage: img).resizable().scaledToFill().frame(width: geo.size.width, height: geo.size.height).clipped()
            }
        } else {
            state.theme.background
        }
    }

    @ViewBuilder private func panelView(_ p: PanelKind) -> some View {
        switch p {
        case .emoji: EmojiPanel(state: state)
        case .gif: GifPanel(state: state)
        case .clipboard: ClipboardPanel(state: state)
        case .tools: ToolsPanel(state: state)
        case .ai: AIPanel(state: state, translate: false)
        case .translate: AIPanel(state: state, translate: true)
        }
    }
}

/// Top strip: suggestions while typing, otherwise the tool buttons. Also shows the
/// little text box used for emoji/GIF search and AI prompts.
@MainActor
struct StripView: View {
    @ObservedObject var state: KeyboardState

    var body: some View {
        HStack(spacing: 4) {
            if let input = state.internalInput {
                stripButton("✕") { state.finishInternal(false) }
                Text(input.text.isEmpty ? input.hint : input.text + "│")
                    .foregroundColor(input.text.isEmpty ? state.theme.hint : state.theme.text)
                    .lineLimit(1).truncationMode(.head)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 12).frame(height: 34)
                    .background(Capsule().fill(state.theme.key))
                stripButton("✓", accent: true) { state.finishInternal(true) }
            } else if state.panel == nil && !state.suggestions.isEmpty {
                stripButton("⋯") { state.suggestions = [] }
                ForEach(Array(state.suggestions.enumerated()), id: \.offset) { i, s in
                    if i > 0 { Rectangle().fill(state.theme.hint.opacity(0.3)).frame(width: 1, height: 22) }
                    Button { state.pick(s) } label: {
                        Text(s).font(.system(size: 17, weight: i == 0 ? .semibold : .regular))
                            .foregroundColor(state.theme.text).lineLimit(1)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    }
                    .buttonStyle(.plain)
                    .simultaneousGesture(LongPressGesture().onEnded { _ in state.forget(s) })
                }
            } else {
                tool(.emoji, "😊"); tool(.gif, "GIF"); tool(.clipboard, "📋"); tool(.ai, "✨")
                tool(.translate, "🌐"); tool(.tools, "🛠")
            }
        }
        .padding(.horizontal, 4)
        .frame(height: 46)
        .background(state.theme.strip)
    }

    private func tool(_ kind: PanelKind, _ icon: String) -> some View {
        let selected = state.panel == kind
        return Button { state.open(kind) } label: {
            Text(icon)
                .font(.system(size: icon == "GIF" ? 14 : 20, weight: icon == "GIF" ? .bold : .regular))
                .foregroundColor(selected ? state.theme.onAccent : state.theme.text)
                .frame(maxWidth: .infinity).frame(height: 38)
                .background(RoundedRectangle(cornerRadius: 10).fill(selected ? state.theme.accent : .clear))
        }.buttonStyle(.plain)
    }

    private func stripButton(_ label: String, accent: Bool = false, action: @escaping () -> Void) -> some View {
        Button { state.feedback(); action() } label: {
            Text(label).font(.system(size: 18))
                .foregroundColor(accent ? state.theme.onAccent : state.theme.text)
                .frame(width: 44, height: 34)
                .background(Capsule().fill(accent ? state.theme.accent : .clear))
        }.buttonStyle(.plain)
    }
}
