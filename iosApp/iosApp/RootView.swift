import MonetaCompose
import SwiftUI

struct RootView: View {
    @Environment(Shell.self) private var shell
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        @Bindable var shell = shell
        TabView(selection: $shell.section) {
            Tab("Операции", systemImage: "list.bullet", value: Shell.Section.operations) { FeedScreen() }
            Tab("Счета", systemImage: "creditcard.fill", value: Shell.Section.accounts) { EmptyScreen(title: "Счета") }
            Tab("Бюджет", systemImage: "wallet.bifold.fill", value: Shell.Section.budget) { EmptyScreen(title: "Бюджет") }
                .badge(Int(shell.strip?.overspentCount ?? 0))
            Tab("Аналитика", systemImage: "chart.bar.fill", value: Shell.Section.analytics) { EmptyScreen(title: "Аналитика") }
            Tab("Ещё", systemImage: "ellipsis", value: Shell.Section.more) { EmptyScreen(title: "Ещё") }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
        .tabViewBottomAccessory { BudgetAccessory(large: textSize >= .xxLarge) }
        .sheet(item: $shell.entry, onDismiss: shell.entryClosed) { EntryView(model: $0.model) }
        .alert(shell.message ?? "", isPresented: Binding { shell.message != nil } set: { if !$0 { shell.message = nil } }) {}
    }
}

private struct EmptyScreen: View {
    let title: String

    var body: some View {
        NavigationStack {
            ContentUnavailableView(title, systemImage: "square.dashed").navigationTitle(title)
        }
    }
}

/// «Свободно» and «Перерасход» on the left, «+» on the right.
private struct BudgetAccessory: View {
    /// Asked from the root: the accessory itself is always given the usual size.
    let large: Bool
    @Environment(Shell.self) private var shell

    var body: some View {
        HStack(spacing: 0) {
            Button { shell.section = .budget } label: { VStack { info }.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading).contentShape(.rect) }
                .buttonStyle(.plain)
                .accessibilityLabel(shell.strip?.spoken ?? "Бюджет")
            Menu {
                Button("Расход", systemImage: "arrow.up.circle", action: shell.newOperation)
            } label: {
                Image(systemName: "plus")
                    .font(.system(size: 19, weight: .semibold))
                    .foregroundStyle(Color(.systemBackground))
                    .frame(width: 40, height: 40)
                    .background(.tint, in: .circle)
                    .accessibilityLabel("Новая операция")
            } primaryAction: { shell.newOperation() }
        }
        .padding(.leading, 18)
        .padding(.trailing, 4)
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
