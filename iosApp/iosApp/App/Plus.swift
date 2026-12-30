import SwiftUI

/// A choice of the held «+».
struct QuickItem: Identifiable {
    let title: String
    let symbol: String
    let run: () -> Void
    var id: String { title }
}

/// The strip above the tabs: a new operation, on every screen.
struct PlusStrip: View {
    /// Asked from the root: the strip itself is always given the usual size.
    let large: Bool
    @Environment(Shell.self) private var shell

    var body: some View {
        HStack(spacing: 0) {
            Text("Новая операция")
                .font(large ? .system(size: 19) : .body)
                .lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityHidden(true)
            Menu {
                ForEach(shell.quickItems) { Button($0.title, icon: $0.symbol, action: $0.run) }
            } label: { sign } primaryAction: { shell.newOperationHere() }
                .menuOrder(.fixed)
                .accessibilityLabel("Новая операция")
        }
        .padding(.leading, 18)
        .padding(.trailing, 4)
    }

    private var sign: some View {
        Image(mt: "add")
            .font(.system(size: 19, weight: .semibold))
            .foregroundStyle(Color(.systemBackground))
            .frame(width: 40, height: 40)
            .background(.tint, in: .circle)
    }
}
