import MonetaCompose
import SwiftUI

/// The root of «Счета», inside the stack of its tab.
struct AccountsTab: View {
    @Environment(Shell.self) private var shell

    var body: some View { AccountsView(shell: shell) }
}

/// The payments of a loan: opened from its card only.
struct SchedulePlace: Hashable { let account: String }

private struct AccountsView: View {
    let shell: Shell
    @StateObject private var kept: Kept<AccountsModel>

    init(shell: Shell) {
        self.shell = shell
        _kept = StateObject(wrappedValue: Kept(AccountsModel(shell: shell)))
    }

    var body: some View {
        @Bindable var model = kept.value
        ComposeScreen("Счета", model.host.screen)
            .tabTitle()
            .toolbar {
                UndoItem(shell: shell)
                ToolbarItem {
                    Menu("Добавить", icon: "add") {
                        Button("Счёт", icon: "account_balance_wallet") { model.addsAccount = true }
                        Button("Долг", icon: "handshake") { shell.newDebt() }
                    }
                    .menuOrder(.fixed)
                    .tint(.primary)
                }
            }
            .sheet(isPresented: $model.addsAccount) { AccountFormSheet(shell: shell, account: nil) }
            .navigationDestination(for: Place.self) { place in
                switch place {
                case .account(let id): AccountView(shell: shell, id: id).id(id)
                case .person(let id): PersonView(shell: shell, id: id).id(id)
                default: DebtsView(shell: shell)
                }
            }
            .navigationDestination(for: SchedulePlace.self) { ScheduleView(shell: shell, account: $0.account) }
    }
}

@Observable
private final class AccountsModel {
    var addsAccount = false
    @ObservationIgnored private(set) var host: ScreenHost<AccountsIosAccountsScreen>!

    init(shell: Shell) {
        host = ScreenHost { AccountsIos(moneta: shell.moneta).accounts(navigator: Navigator(shell: shell, model: self)) }
    }

    private final class Navigator: AccountsIosAccountsNavigator {
        private weak var shell: Shell?
        private weak var model: AccountsModel?

        init(shell: Shell, model: AccountsModel) {
            self.shell = shell
            self.model = model
        }

        func openBudget() { shell?.section = .budget }
        func openAccount(id: String) { shell?.push(Place.account(id)) }
        func openDebts() { shell?.push(Place.debts) }
        func doNewAccount() { model?.addsAccount = true }
    }
}

private struct ScheduleView: View {
    @StateObject private var host: ScreenHost<AccountsIosScheduleScreen>
    @Environment(\.dynamicTypeSize) private var textSize

    init(shell: Shell, account: String) {
        _host = StateObject(wrappedValue: ScreenHost { AccountsIos(moneta: shell.moneta).schedule(accountId: account) })
    }

    var body: some View { ComposeScreen(textSize.isAccessibilitySize ? "График" : "График платежей", host.screen).stepTitle() }
}
