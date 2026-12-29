import MonetaCompose
import Observation
import SwiftUI

/// «Долги».
struct DebtsView: View {
    let shell: Shell
    @StateObject private var host: ScreenHost<DebtsIosDebtsScreen>

    init(shell: Shell) {
        self.shell = shell
        _host = StateObject(wrappedValue: ScreenHost { AccountsIos(moneta: shell.moneta).debts { [weak shell] in shell?.push(Place.person($0)) } })
    }

    var body: some View {
        ComposeScreen("Долги", host.screen)
            .toolbar { UndoItem(shell: shell) }
            .plus { PlusAction("Новый долг") { shell.newDebt() } }
    }
}

/// A person: what is owed and the history.
struct PersonView: View {
    let shell: Shell
    let id: String
    @StateObject private var kept: Kept<PersonModel>

    init(shell: Shell, id: String) {
        self.shell = shell
        self.id = id
        _kept = StateObject(wrappedValue: Kept(PersonModel(shell: shell, id: id)))
    }

    var body: some View {
        @Bindable var model = kept.value
        ComposeScreen(model.title, model.host.screen)
            .toolbar {
                UndoItem(shell: shell)
                ToolbarItem {
                    Menu("Ещё", systemImage: "ellipsis") {
                        Button("Переименовать", systemImage: "pencil") {
                            model.name = model.title
                            model.renames = true
                        }
                        Button("Удалить", systemImage: "trash", role: .destructive, action: model.host.screen.delete)
                    }
                    .tint(.primary)
                }
            }
            .leaves(model.exit)
            .plus { PlusAction("Операция с долгом") { [model] in shell.newDebt(person: id, kind: model.host.screen.defaultKind) } }
            .alert("Имя", isPresented: $model.renames) {
                TextField("Имя", text: $model.name)
                Button("Отмена", role: .cancel) {}
                Button("Сохранить") { model.host.screen.rename(name: model.name) }
                    .disabled(model.name.trimmingCharacters(in: .whitespaces).isEmpty)
            }
    }
}

@Observable
private final class PersonModel {
    /// Not empty: the bar gives no room to a large title that comes later.
    var title = "\u{00A0}"
    var name = ""
    var renames = false
    @ObservationIgnored let exit: ScreenExit
    @ObservationIgnored private(set) var host: ScreenHost<DebtsIosPersonScreen>!

    init(shell: Shell, id: String) {
        exit = ScreenExit { [weak shell] in if shell?.paths[.accounts]?.isEmpty == false { shell?.paths[.accounts]?.removeLast() } }
        host = ScreenHost { AccountsIos(moneta: shell.moneta).person(id: id, navigator: Navigator(shell: shell, model: self)) }
    }

    private final class Navigator: DebtsIosPersonNavigator {
        private weak var shell: Shell?
        private weak var model: PersonModel?

        init(shell: Shell, model: PersonModel) {
            self.shell = shell
            self.model = model
        }

        func showTitle(name: String) { model?.title = name }
        func doNewDebt(personId: String, kind: String) { shell?.newDebt(person: personId, kind: kind) }
        func openOperation(id: String) { shell?.editOperation(id) }
        func deleteOperation(id: String) { shell?.deleteOperation(id) }
        func showMessage(text: String) { shell?.message = text }

        /// See the card of an account: the arrow goes on to the list.
        func close() { model?.exit.leave() }
    }
}
