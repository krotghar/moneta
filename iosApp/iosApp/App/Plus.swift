import SwiftUI

/// What «+» of the strip does on a screen; its title is written on the left.
struct PlusAction {
    struct Item: Identifiable {
        let title: String
        let symbol: String
        let run: () -> Void
        var id: String { title }
    }

    let title: String
    var symbol = "add"
    /// One item — it runs at once, more — «+» opens a menu of them.
    let items: [Item]

    init(_ title: String, symbol: String = "add", run: @escaping () -> Void) {
        self.title = title
        self.symbol = symbol
        items = [Item(title: title, symbol: symbol, run: run)]
    }

    init(_ title: String, menu: [Item]) {
        self.title = title
        items = menu
    }
}

extension View {
    /// The action of «+» while this screen is on top of its tab. Without it «+» writes a new operation.
    /// `id` — what the action depends on, such as the chosen segment.
    func plus(id: some Hashable = 0, _ action: @escaping () -> PlusAction?) -> some View {
        modifier(PlusModifier(id: AnyHashable(id), action: action))
    }
}

private struct PlusModifier: ViewModifier {
    let id: AnyHashable
    let action: () -> PlusAction?
    @Environment(Shell.self) private var shell
    @Environment(\.section) private var section

    func body(content: Content) -> some View {
        content
            .onAppear { shell.plus[section] = action() }
            .onChange(of: id) { shell.plus[section] = action() }
    }
}

/// The strip above the tabs: on the feed — «Свободно» and «Перерасход», elsewhere — what «+» does here.
struct PlusStrip: View {
    /// Asked from the root: the strip itself is always given the usual size.
    let large: Bool
    @Environment(Shell.self) private var shell

    var body: some View {
        HStack(spacing: 0) {
            if showsBudget {
                Button { shell.section = .budget } label: { side { info } }
                    .buttonStyle(.plain)
                    .accessibilityLabel(shell.strip?.spoken ?? "Бюджет")
            } else {
                Text(action.title)
                    .font(large ? .system(size: 19) : .body)
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityHidden(true)
            }
            plus
        }
        .padding(.leading, 18)
        .padding(.trailing, 4)
    }

    private var action: PlusAction { shell.plus[shell.section] ?? PlusAction("Новая операция", run: shell.newOperation) }

    private var showsBudget: Bool { shell.section == .operations && shell.paths[.operations, default: .init()].isEmpty }

    @ViewBuilder private var plus: some View {
        if action.items.count > 1 {
            Menu { items(action.items) } label: { sign }.menuOrder(.fixed).accessibilityLabel(action.title)
        } else {
            Menu { items(shell.quickItems) } label: { sign } primaryAction: { action.items.first?.run() }.menuOrder(.fixed).accessibilityLabel(action.title)
        }
    }

    private func items(_ items: [PlusAction.Item]) -> some View {
        ForEach(items) { Button($0.title, icon: $0.symbol, action: $0.run) }
    }

    private var sign: some View {
        Image(mt: action.symbol)
            .font(.system(size: 19, weight: .semibold))
            .foregroundStyle(Color(.systemBackground))
            .frame(width: 40, height: 40)
            .background(.tint, in: .circle)
    }

    private func side(@ViewBuilder _ content: () -> some View) -> some View {
        VStack(content: content).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading).contentShape(.rect)
    }

    @ViewBuilder private var info: some View {
        if let strip = shell.strip {
            VStack(alignment: .leading, spacing: 0) {
                if strip.lacking || !(large && strip.overspent != nil) {
                    line(strip.lacking ? "Не хватает" : "Свободно", strip.free, alarm: strip.lacking)
                }
                if let overspent = strip.overspent, !(large && strip.lacking) { line("Перерасход", overspent, alarm: true) }
            }
            .font(large ? .system(size: 19) : .system(size: 14))
        }
    }

    private func line(_ title: String, _ amount: String, alarm: Bool) -> some View {
        Text("\(title) \(Text(amount).fontWeight(.semibold))")
            .monospacedDigit()
            .lineLimit(1)
            .foregroundStyle(alarm ? Color.overspent : Color.primary)
    }
}

extension Color {
    static let overspent = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(red: 1, green: 0.412, blue: 0.38, alpha: 1) : UIColor(red: 0.843, green: 0, blue: 0.082, alpha: 1) })
}
