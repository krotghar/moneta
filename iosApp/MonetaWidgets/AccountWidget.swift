import AppIntents
import SwiftUI
import WidgetKit

struct AccountEntity: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Счёт"
    static let defaultQuery = AccountQuery()

    let id: String
    let name: String
    var symbol: String?

    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(name)", image: symbol.map { .init(systemName: $0) }) }
}

struct AccountQuery: EntityQuery {
    func entities(for ids: [String]) async throws -> [AccountEntity] {
        let accounts = Snapshot.read()?.allAccounts ?? []
        return ids.map { id in accounts.first { $0.id == id }.map(AccountEntity.init) ?? AccountEntity(id: id, name: "Нет такого счёта") }
    }

    func suggestedEntities() async throws -> [AccountEntity] { Snapshot.read()?.allAccounts.map(AccountEntity.init) ?? [] }
}

extension AccountEntity {
    init(_ account: Snapshot.Account) { self.init(id: account.id, name: account.name, symbol: account.symbol) }
}

struct ChooseAccount: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Счёт"
    @Parameter(title: "Счёт", optionsProvider: BudgetAccounts()) var account: AccountEntity?
}

/// This widget turns among the accounts of the budget only.
private struct BudgetAccounts: DynamicOptionsProvider {
    func results() async throws -> [AccountEntity] { Snapshot.read()?.accounts.map(AccountEntity.init) ?? [] }
}

/// What was touched in a widget. iOS gives a widget no name of its own: those with the same account in the settings turn together.
private struct AccountState {
    let chosen: String?
    private var store: UserDefaults? { UserDefaults(suiteName: SharedFolder.group) }
    private var key: String { chosen ?? "any" }

    var hidden: Bool {
        get { store?.bool(forKey: "widget.hidden.\(key)") ?? false }
        nonmutating set { store?.set(newValue, forKey: "widget.hidden.\(key)") }
    }

    var turned: String? {
        get { store?.string(forKey: "widget.account.\(key)") }
        nonmutating set { store?.set(newValue, forKey: "widget.account.\(key)") }
    }

    /// The account turned to, else the chosen one, else the first.
    func shown(of accounts: [Snapshot.Account]) -> Snapshot.Account? {
        accounts.first { $0.id == turned } ?? accounts.first { $0.id == chosen } ?? accounts.first
    }
}

struct NextAccount: AppIntent {
    static let title: LocalizedStringResource = "Следующий счёт"
    static let isDiscoverable = false
    @Parameter(title: "Счёт") var chosen: String?

    init() {}
    init(chosen: String?) { self.chosen = chosen }

    func perform() async throws -> some IntentResult {
        let state = AccountState(chosen: chosen)
        let accounts = Snapshot.read()?.accounts ?? []
        if let shown = state.shown(of: accounts), let place = accounts.firstIndex(where: { $0.id == shown.id }) {
            state.turned = accounts[(place + 1) % accounts.count].id
        }
        return .result()
    }
}

struct HideBalance: AppIntent {
    static let title: LocalizedStringResource = "Скрыть сумму"
    static let isDiscoverable = false
    @Parameter(title: "Счёт") var chosen: String?

    init() {}
    init(chosen: String?) { self.chosen = chosen }

    func perform() async throws -> some IntentResult {
        let state = AccountState(chosen: chosen)
        state.hidden.toggle()
        return .result()
    }
}

/// An account: a touch of the name turns to the next one, of the sum hides it.
struct AccountWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "account", intent: ChooseAccount.self, provider: ChosenProvider()) { entry in
            AccountView(money: entry.money, chosen: entry.choice.account?.id).widgetBackground()
        }
        .configurationDisplayName("Счёт")
        .description("Остаток счёта и новая операция")
        .supportedFamilies([.systemSmall])
    }
}

private struct AccountView: View {
    let money: MoneyEntry
    let chosen: String?

    var body: some View {
        let state = AccountState(chosen: chosen)
        if let snapshot = money.snapshot, !money.isEmpty {
            if let account = state.shown(of: snapshot.accounts) {
                content(account, hidden: state.hidden).widgetURL(AppLink.account(account.id).url)
            } else {
                Note(title: "Нет счетов в бюджете", symbol: "creditcard.fill")
            }
        } else {
            Note.openApp
        }
    }

    private func content(_ account: Snapshot.Account, hidden: Bool) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Button(intent: NextAccount(chosen: chosen)) {
                VStack(alignment: .leading, spacing: 8) {
                    Image(systemName: account.symbol).font(.system(size: 17, weight: .semibold))
                    Name(text: account.name)
                }
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .contentShape(.rect)
            }
            .accessibilityLabel("Счёт \(account.name)")
            .accessibilityHint("Следующий счёт")
            .overlay(alignment: .topTrailing) {
                Button(intent: NewExpenseFromWidget(account: account.id)) {
                    Image(systemName: "plus").font(.system(size: 24, weight: .semibold)).foregroundStyle(Color.main).widgetAccentable()
                        .frame(width: 44, height: 44, alignment: .topTrailing)
                        .contentShape(.rect)
                }
                .accessibilityLabel("Новая операция")
            }
            Button(intent: HideBalance(chosen: chosen)) {
                Amount(text: hidden ? account.hidden : account.balance, alarm: account.negative && !hidden)
                    .frame(maxWidth: .infinity, minHeight: 44, alignment: .bottomLeading)
                    .contentShape(.rect)
            }
            .accessibilityLabel(hidden ? "Сумма скрыта" : account.spoken)
            .accessibilityHint(hidden ? "Показать сумму" : "Скрыть сумму")
        }
        .buttonStyle(.plain)
    }
}
