import MonetaCompose
import SwiftUI

/// «Категории и метки», for `Place.categories`.
struct CategoriesView: View {
    let shell: Shell
    @StateObject private var kept: Kept<CategoriesModel>

    init(shell: Shell) {
        self.shell = shell
        _kept = StateObject(wrappedValue: Kept(CategoriesModel(shell: shell)))
    }

    var body: some View {
        @Bindable var model = kept.value
        ComposeScreen("Категории и метки", model.host.screen)
            .stepTitle()
            .toolbar {
                UndoItem(shell: shell)
                ToolbarItem {
                    Menu("Добавить", icon: "add") {
                        Button("Категория", icon: "category", action: model.host.screen.addCategory)
                        Button("Метка", icon: "sell", action: model.host.screen.addTag)
                    }
                    .menuOrder(.fixed)
                    .tint(.primary)
                }
            }
            .asks($model.question)
            .sheet(item: $model.sheet) { sheet in
                switch sheet {
                case let .category(id, parent, income):
                    PageSheet(onMessageLeft: say) { MoreIos(moneta: shell.moneta).category(id: id, parentId: parent, income: income, host: $0) }
                case let .tag(id):
                    PageSheet(onMessageLeft: say) { MoreIos(moneta: shell.moneta).tag(id: id, host: $0) }
                }
            }
    }

    private func say(_ text: String) { shell.message = text }
}

private enum CategorySheet: Identifiable, Hashable {
    case category(String?, parent: String?, income: Bool)
    case tag(String?)

    var id: Self { self }
}

@Observable
private final class CategoriesModel {
    var question: PageQuestion?
    var sheet: CategorySheet?
    @ObservationIgnored private(set) var host: ScreenHost<CategoriesIosCategoriesScreen>!

    init(shell: Shell) {
        host = ScreenHost { MoreIos(moneta: shell.moneta).categories(navigator: Navigator(shell: shell, model: self)) }
    }

    private final class Navigator: CategoriesIosCategoriesNavigator {
        private weak var shell: Shell?
        private weak var model: CategoriesModel?

        init(shell: Shell, model: CategoriesModel) {
            self.shell = shell
            self.model = model
        }

        func openCategory(id: String) { model?.sheet = .category(id, parent: nil, income: false) }
        func addCategory(parentId: String?, income: Bool) { model?.sheet = .category(nil, parent: parentId, income: income) }
        func openTag(id: String?) { model?.sheet = .tag(id) }
        func showMessage(text: String) { shell?.message = text }
        func ask(question: PageQuestion) { model?.question = question }
    }
}

/// «Получатели», for `Place.payees`.
struct PayeesView: View {
    let shell: Shell
    @StateObject private var kept: Kept<PayeesModel>
    @State private var search = ""

    init(shell: Shell) {
        self.shell = shell
        _kept = StateObject(wrappedValue: Kept(PayeesModel(shell: shell)))
    }

    var body: some View {
        @Bindable var model = kept.value
        ComposeScreen("Получатели", model.host.screen)
            .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Найти")
            .onChange(of: search) { model.host.screen.search(text: search) }
            .stepTitle()
            .toolbar { UndoItem(shell: shell) }
            .sheet(item: $model.sheet) { sheet in
                switch sheet {
                case .payee(let id): PayeeSheet(shell: shell, id: id)
                case .merge(let id): MergeSheet(shell: shell, id: id)
                }
            }
    }
}

private struct PayeeSheet: View {
    let shell: Shell
    let id: String
    @State private var merges = false

    var body: some View {
        PageSheet(onMessageLeft: { shell.message = $0 }) { MoreIos(moneta: shell.moneta).payee(id: id, host: $0) { merges = true } }
            // The payee is gone after a merge, and its sheet goes after this one.
            .sheet(isPresented: $merges) { MergeSheet(shell: shell, id: id) }
    }
}

private struct MergeSheet: View {
    let shell: Shell
    let id: String

    var body: some View {
        PageSheet(search: { $0.search(text: $1) }, onMessageLeft: { shell.message = $0 }) { MoreIos(moneta: shell.moneta).merge(id: id, host: $0) }
    }
}

private enum PayeeSheetKind: Identifiable, Hashable {
    case payee(String), merge(String)

    var id: Self { self }
}

@Observable
private final class PayeesModel {
    var sheet: PayeeSheetKind?
    @ObservationIgnored private(set) var host: ScreenHost<CategoriesIosPayeesScreen>!

    init(shell: Shell) {
        host = ScreenHost { MoreIos(moneta: shell.moneta).payees(navigator: Navigator(shell: shell, model: self)) }
    }

    private final class Navigator: CategoriesIosPayeesNavigator {
        private weak var shell: Shell?
        private weak var model: PayeesModel?

        init(shell: Shell, model: PayeesModel) {
            self.shell = shell
            self.model = model
        }

        func openPayee(id: String) { model?.sheet = .payee(id) }
        func mergePayee(id: String) { model?.sheet = .merge(id) }
        func showMessage(text: String) { shell?.message = text }
    }
}
