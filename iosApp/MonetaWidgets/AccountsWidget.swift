import AppIntents
import SwiftUI
import WidgetKit

struct ChooseAccounts: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Счета"
    /// The widget showed envelopes at first: with the old names those already on the screen go on.
    static let persistentIdentifier = "ChooseEnvelopes"
    @Parameter(title: "Счета", size: [.systemMedium: 4]) var accounts: [AccountEntity]?
}

/// Four accounts and «+».
struct AccountsWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "envelopes", intent: ChooseAccounts.self, provider: ChosenProvider()) { entry in
            AccountsView(money: entry.money, chosen: entry.choice.accounts?.map(\.id) ?? []).widgetBackground()
        }
        .configurationDisplayName("Счета")
        .description("Остатки четырёх счетов и новая операция")
        .supportedFamilies([.systemMedium])
    }
}

private struct AccountsView: View {
    let money: MoneyEntry
    let chosen: [String]

    var body: some View {
        HStack(spacing: 12) {
            if let snapshot = money.snapshot, !money.isEmpty {
                let shown = Array(accounts(of: snapshot).prefix(4))
                if shown.isEmpty { Note(title: chosen.isEmpty ? "Счетов пока нет" : "Выберите счета", symbol: "creditcard.fill") } else { grid(shown) }
            } else {
                Note.openApp
            }
            Link(destination: AppLink.newExpense(account: nil).url) { PlusSign() }
        }
    }

    private func accounts(of snapshot: Snapshot) -> [Snapshot.Account] {
        let all = snapshot.allAccounts
        return chosen.isEmpty ? all : chosen.compactMap { id in all.first { $0.id == id } }
    }

    /// One or two take a row each, the third of three takes a whole row: no place is left empty.
    private func grid(_ shown: [Snapshot.Account]) -> some View {
        let rows = shown.count < 3 ? shown.map { [$0] } : [Array(shown[..<2]), Array(shown[2...])]
        return Grid(alignment: .leading, horizontalSpacing: 12, verticalSpacing: 14) {
            ForEach(rows, id: \.first?.id) { row in
                GridRow { ForEach(row, id: \.id) { cell($0).gridCellColumns(row.count == 1 && shown.count > 2 ? 2 : 1) } }
            }
        }
        .frame(maxWidth: .infinity)
    }

    private func cell(_ account: Snapshot.Account) -> some View {
        Link(destination: AppLink.account(account.id).url) {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 5) {
                    Image(systemName: account.symbol).font(.system(size: 12))
                    Text(account.name).font(.system(size: 14)).lineLimit(1)
                }
                .foregroundStyle(.secondary)
                Amount(text: account.balance, alarm: account.negative, size: 18)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(.rect)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(account.name), \(account.spoken)")
        }
    }
}
