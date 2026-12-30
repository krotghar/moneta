import MonetaCompose
import Observation
import SwiftUI

/// The card of an account.
struct AccountView: View {
    let shell: Shell
    let id: String
    @StateObject private var kept: Kept<AccountModel>

    init(shell: Shell, id: String) {
        self.shell = shell
        self.id = id
        _kept = StateObject(wrappedValue: Kept(AccountModel(shell: shell, id: id)))
    }

    private var model: AccountModel { kept.value }

    var body: some View {
        @Bindable var model = kept.value
        ComposeScreen(model.bar?.title ?? "\u{00A0}", model.host.screen)
            .stepTitle()
            .toolbar {
                UndoItem(shell: shell)
                ToolbarItem { actions }
            }
            .onAppear {
                let card = kept.value
                shell.card = (id, { [weak card] in card?.bar?.takesTransfers ?? false })
            }
            // Another card may have appeared before this one goes.
            .onDisappear { if shell.card?.id == id { shell.card = nil } }
            .deletesAccount($model.deletion, delete: model.host.screen.delete) { model.host.screen.setArchived(archived: true) }
            .leaves(model.exit)
            .sheet(item: $model.sheet, onDismiss: model.sheetClosed) { sheet in
                switch sheet {
                case .form: AccountFormSheet(shell: shell, account: id)
                case .goal(let goal): GoalSheet(shell: shell, account: id, goal: goal) { model.next = $0 }
                case .split(let source, let takeBack): SplitSheet(shell: shell, account: id, source: source, takeBack: takeBack)
                }
            }
    }

    private var actions: some View {
        Menu("Ещё", icon: "more_horiz") {
            Button("Перевод", icon: "swap_horiz") {
                if model.bar?.takesTransfers ?? false { shell.newOperation(.transfer, to: id) } else { shell.newOperation(.transfer, account: id) }
            }
            Button("Изменить счёт", icon: "edit") { model.sheet = .form }
            if let bar = model.bar {
                if bar.archived {
                    Button("Вернуть счёт", icon: "visibility") { model.host.screen.setArchived(archived: false) }
                } else {
                    Button("Скрыть счёт", icon: "visibility_off") { model.host.screen.setArchived(archived: true) }
                }
                Button("Удалить счёт", icon: "delete", role: .destructive) { model.deletion = .init(hasOperations: bar.hasOperations, archived: bar.archived) }
            }
        }
        .tint(.primary)
    }
}

@Observable
private final class AccountModel {
    enum Sheet: Identifiable, Hashable {
        case form, goal(String?), split(source: String?, takeBack: Bool)
        var id: Self { self }
    }

    var bar: AccountsIosAccountBar?
    var sheet: Sheet?
    var deletion: AccountDeletion?
    @ObservationIgnored var next: GoalModel.Next?
    @ObservationIgnored let exit: ScreenExit
    @ObservationIgnored private(set) var host: ScreenHost<AccountsIosAccountScreen>!
    @ObservationIgnored private weak var shell: Shell?
    @ObservationIgnored private let id: String

    init(shell: Shell, id: String) {
        self.shell = shell
        self.id = id
        exit = ScreenExit { [weak shell] in shell?.paths[.accounts] = NavigationPath() }
        host = ScreenHost { AccountsIos(moneta: shell.moneta).account(id: id, navigator: Navigator(shell: shell, model: self, id: id)) }
    }

    /// What was chosen in the sheet of a goal: one sheet cannot open over another one that is going away.
    func sheetClosed() {
        defer { next = nil }
        switch next {
        case .topUp(let goal): shell?.topUp(account: id, goal: goal)
        case .moveOut(let goal): sheet = .split(source: goal, takeBack: false)
        case nil: break
        }
    }

    private final class Navigator: AccountsIosAccountNavigator {
        private weak var shell: Shell?
        private weak var model: AccountModel?
        private let id: String

        init(shell: Shell, model: AccountModel, id: String) {
            self.shell = shell
            self.model = model
            self.id = id
        }

        func showAccount(account: AccountsIosAccountBar) { model?.bar = account }
        func openOperation(id: String) { shell?.editOperation(id) }
        func repeatOperation(id: String) { shell?.repeatOperation(id) }
        func deleteOperation(id: String) { shell?.deleteOperation(id) }
        func openOccurrence(ruleId: String, date: String) { shell?.openOccurrence(rule: ruleId, date: date) }
        func postOccurrence(ruleId: String, date: String) { shell?.postOccurrence(rule: ruleId, date: date) }
        func openRule(ruleId: String) { shell?.openRule(ruleId) }
        func doNewLoanRule(accountId: String) { shell?.newLoanRule(account: accountId) }
        func openSchedule() { shell?.push(SchedulePlace(account: id)) }
        func openGoal(id: String?) { model?.sheet = .goal(id) }
        func openSplit(takeBack: Bool) { model?.sheet = .split(source: nil, takeBack: takeBack) }
        func showMessage(text: String) { shell?.message = text }

        /// The stack is set and not left through its binding: the arrow of what was done here goes on to the list.
        func close() { model?.exit.leave() }
    }
}
