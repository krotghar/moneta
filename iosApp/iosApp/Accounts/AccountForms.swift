import MonetaCompose
import Observation
import SwiftUI

/// «Новый счёт» and «Изменить счёт».
struct AccountFormSheet: View {
    @StateObject private var kept: Kept<AccountFormModel>

    init(shell: Shell, account: String?) { _kept = StateObject(wrappedValue: Kept(AccountFormModel(shell: shell, account: account))) }

    var body: some View {
        @Bindable var model = kept.value
        let screen = model.host.screen
        EditSheet(model: model, screen: screen, save: screen.save)
            .confirmationDialog("Пересчитать бюджет прошлых месяцев?", isPresented: $model.asksRecount, titleVisibility: .visible) {
                Button("Пересчитать", action: screen.saveRecounting)
                Button("Отмена", role: .cancel) {}
            }
            .confirmationDialog("Изменения не записаны", isPresented: $model.asksHide, titleVisibility: .visible) {
                Button("Скрыть счёт", role: .destructive, action: screen.hide)
                Button("Продолжить", role: .cancel) {}
            }
            .deletesAccount($model.deletion, loses: model.bar?.edited ?? false, delete: screen.delete, hide: screen.hide)
    }
}

@Observable
final class AccountFormModel: EditModel {
    var asksRecount = false
    var asksHide = false
    var deletion: AccountDeletion?
    @ObservationIgnored private(set) var host: ScreenHost<AccountsIosAccountFormScreen>!

    init(shell: Shell, account: String?) {
        super.init()
        host = ScreenHost { AccountsIos(moneta: shell.moneta).accountForm(accountId: account, navigator: Navigator(self)) }
    }

    private final class Navigator: EditNavigator, AccountsIosAccountFormNavigator {
        private var model: AccountFormModel? { form as? AccountFormModel }

        func askRecount() { model?.asksRecount = true }
        func askDelete(hasOperations: Bool, archived: Bool) { model?.deletion = .init(hasOperations: hasOperations, archived: archived) }
        func askHide() { model?.asksHide = true }
    }
}

/// «Удалить счёт»: an account with operations can only be hidden.
enum AccountDeletion {
    case asked, refused, refusedHidden

    init(hasOperations: Bool, archived: Bool) { self = !hasOperations ? .asked : archived ? .refusedHidden : .refused }
}

extension View {
    /// `loses` — hiding would drop what is typed in the form.
    func deletesAccount(_ deletion: Binding<AccountDeletion?>, loses: Bool = false, delete: @escaping () -> Void, hide: @escaping () -> Void) -> some View {
        confirmationDialog(
            deletion.wrappedValue == .asked ? "Удалить счёт?" : "У счёта есть операции, удалить его нельзя",
            isPresented: Binding { deletion.wrappedValue != nil } set: { if !$0 { deletion.wrappedValue = nil } },
            titleVisibility: .visible,
            presenting: deletion.wrappedValue
        ) { asked in
            switch asked {
            case .asked: Button("Удалить", role: .destructive, action: delete)
            case .refused: Button(loses ? "Скрыть, не сохраняя изменений" : "Скрыть счёт", role: loses ? .destructive : nil, action: hide)
            case .refusedHidden: EmptyView()
            }
            Button(asked == .refusedHidden ? "Понятно" : "Отмена", role: asked == .refusedHidden ? nil : .cancel) {}
        }
    }
}

/// A goal of an account; what is chosen in it runs once the sheet has gone.
struct GoalSheet: View {
    @StateObject private var kept: Kept<GoalModel>

    init(shell: Shell, account: String, goal: String?, next: @escaping (GoalModel.Next) -> Void) {
        _kept = StateObject(wrappedValue: Kept(GoalModel(shell: shell, account: account, goal: goal, next: next)))
    }

    var body: some View {
        let model = kept.value
        EditSheet(model: model, screen: model.host.screen, save: model.host.screen.save)
            .confirmationDialog(
                "Изменения не записаны",
                isPresented: Binding { model.closing != nil } set: { if !$0 { model.closing = nil } },
                titleVisibility: .visible,
                presenting: model.closing
            ) { closed in
                Button(closed ? "Закрыть цель" : "Открыть снова", role: .destructive) { model.host.screen.setClosed(closed: closed) }
                Button("Продолжить", role: .cancel) {}
            }
    }
}

@Observable
final class GoalModel: EditModel {
    enum Next { case topUp(String), moveOut(String) }

    /// The goal is to be closed (`true`) or opened, and the form has changes.
    var closing: Bool?

    @ObservationIgnored private(set) var host: ScreenHost<AccountsIosGoalScreen>!
    @ObservationIgnored private let next: (Next) -> Void

    init(shell: Shell, account: String, goal: String?, next: @escaping (Next) -> Void) {
        self.next = next
        super.init()
        host = ScreenHost { AccountsIos(moneta: shell.moneta).goal(accountId: account, goalId: goal, navigator: Navigator(self)) }
    }

    private final class Navigator: EditNavigator, AccountsIosGoalNavigator {
        func topUp(goalId: String) { leave(for: .topUp(goalId)) }
        func moveOut(goalId: String) { leave(for: .moveOut(goalId)) }
        func askClosing(closed: Bool) { (form as? GoalModel)?.closing = closed }

        private func leave(for next: Next) {
            guard let model = form as? GoalModel else { return }
            model.leave { [weak model] in model?.next(next) }
        }
    }
}

/// «Разложить», «Переложить» and «Убрать из целей».
struct SplitSheet: View {
    @StateObject private var kept: Kept<SplitModel>

    init(shell: Shell, account: String, source: String?, takeBack: Bool) {
        _kept = StateObject(wrappedValue: Kept(SplitModel(shell: shell, account: account, source: source, takeBack: takeBack)))
    }

    var body: some View { EditSheet(model: kept.value, screen: kept.value.host.screen, save: kept.value.host.screen.save) }
}

@Observable
final class SplitModel: EditModel {
    @ObservationIgnored private(set) var host: ScreenHost<AccountsIosSplitScreen>!

    init(shell: Shell, account: String, source: String?, takeBack: Bool) {
        super.init()
        host = ScreenHost { AccountsIos(moneta: shell.moneta).split(accountId: account, source: source, takeBack: takeBack, navigator: EditNavigator(self)) }
    }
}
