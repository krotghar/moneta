import MonetaCompose
import SwiftUI

typealias BudgetStep = BudgetIosBudgetStep
typealias BudgetPage = BudgetIosBudgetPage

/// The root of «Бюджет», inside the stack of its tab.
struct BudgetTab: View {
    @Environment(Shell.self) private var shell

    var body: some View { MonthView(shell: shell) }
}

private struct MonthView: View {
    let shell: Shell
    @StateObject private var tab: BudgetTabModel
    @State private var narrow = false

    init(shell: Shell) {
        self.shell = shell
        _tab = StateObject(wrappedValue: BudgetTabModel(shell: shell))
    }

    var body: some View {
        ComposeScreen("Бюджет", tab.screen)
            .onGeometryChange(for: Bool.self) { $0.size.width < 400 } action: { narrow = $0 }
            .toolbar {
                UndoItem(shell: shell)
                if let bar = tab.bar, bar.started { MonthItems(screen: tab.screen, bar: bar, arrows: !(narrow && shell.undo != nil)) }
            }
            .tabTitle()
            .navigationDestination(for: BudgetStep.self) { DetailsView(shell: shell, tab: tab, step: $0) }
            .navigationDestination(for: Place.self) { place in
                if case let .envelope(category, month) = place {
                    DetailsView(shell: shell, tab: tab, step: tab.budget.details(categoryId: category), month: month)
                }
            }
            .sheet(item: $tab.sheet, onDismiss: tab.sheetClosed) { BudgetSheetView(model: $0) }
            .sheet(isPresented: $tab.addsCategory) { NewCategorySheet(shell: shell, screen: tab.screen) { shell.message = $0 } }
    }
}

/// The form of «Ещё», and the month shows what it has added.
struct NewCategorySheet: View {
    let shell: Shell
    let screen: BudgetIosBudgetScreen
    let onMessageLeft: (String) -> Void

    var body: some View {
        PageSheet(onMessageLeft: onMessageLeft) { MoreIos(moneta: shell.moneta).addCategory(host: $0, onSaved: screen.showNewCategory(id:)) }
    }
}

/// The month with the arrows around it; a touch of the name opens the list of the months.
private struct MonthItems: ToolbarContent {
    let screen: BudgetIosBudgetScreen
    let bar: BudgetIosMonthBar
    /// Without them the name of the tab is not cut beside the arrow of undo on a narrow phone.
    let arrows: Bool

    var body: some ToolbarContent {
        ToolbarItemGroup {
            if arrows { Button("Предыдущий месяц", icon: "chevron_left", action: screen.previousMonth).tint(.primary).disabled(!bar.canGoBack) }
            Menu(bar.title) {
                ForEach(bar.months, id: \.title) { month in
                    Toggle(month.title, isOn: Binding { month.selected } set: { _ in screen.select(choice: month) })
                }
            }
            .menuOrder(.fixed)
            .tint(.primary)
            .accessibilityLabel("Месяц, \(bar.title)")
            if arrows { Button("Следующий месяц", icon: "chevron_right", action: screen.nextMonth).tint(.primary).disabled(!bar.canGoForward) }
        }
    }
}

/// An envelope or a group, a step deeper in the tab.
private struct DetailsView: View {
    let shell: Shell
    @StateObject private var host: PageHost

    init(shell: Shell, tab: BudgetTabModel, step: BudgetStep, month: String? = nil) {
        self.shell = shell
        _host = StateObject(wrappedValue: PageHost {
            if let month { tab.screen.showMonth(month: month) }
            return tab.screen.screen(step: step, host: tab.navigator, inSheet: false)
        })
    }

    var body: some View {
        ComposeScreen(host.bar?.title ?? "", host.page)
            .stepTitle()
            .toolbar { UndoItem(shell: shell) }
    }
}

/// Keeps a page as long as its view lives, with what its bar shows.
final class PageHost: ObservableObject {
    let page: BudgetPage
    @Published private(set) var bar: BudgetIosBudgetBar?

    init(_ make: () -> BudgetPage) {
        page = make()
        page.onBar = { [weak self] in self?.bar = $0 }
    }

    deinit { page.dispose() }
}

/// The month of the tab and the sheet over it.
final class BudgetTabModel: ObservableObject {
    let budget: BudgetIos
    private(set) var screen: BudgetIosBudgetScreen!
    fileprivate let navigator = TabNavigator()
    private let shell: Shell
    @Published private(set) var bar: BudgetIosMonthBar?
    @Published var sheet: BudgetSheet?
    @Published var addsCategory = false
    private var lastSheet: BudgetSheet?

    init(shell: Shell) {
        self.shell = shell
        budget = BudgetIos(moneta: shell.moneta)
        navigator.tab = self
        screen = budget.month(navigator: navigator)
        screen.onBar = { [weak self] in self?.bar = $0 }
    }

    deinit { screen.dispose() }

    fileprivate func open(_ step: BudgetStep) {
        if step.place == .details { return shell.push(step) }
        let opened = BudgetSheet(shell: shell, budget: budget, screen: screen, root: step)
        lastSheet = opened
        sheet = opened
    }

    fileprivate func openEntry(_ target: any OperationsIosEntryTarget) { shell.open(target) }
    fileprivate func newExpense(_ category: String) { shell.newOperation(.expense, category: category) }
    fileprivate func openOperation(_ id: String) { shell.editOperation(id) }
    fileprivate func openUncategorized() { shell.show(.uncategorized) }
    fileprivate func openCategories() { shell.show(.categories) }
    fileprivate func openCurrency() { shell.showMore() }
    fileprivate func goBack() { shell.path(.budget).wrappedValue = NavigationPath() }

    /// An alert has to come from what is on top.
    fileprivate func say(_ text: String) {
        if let sheet { sheet.message = text } else { shell.message = text }
    }

    /// What a closed sheet had to say is said here.
    func sheetClosed() {
        if let text = lastSheet?.message { shell.message = text }
        lastSheet = nil
    }
}

private final class TabNavigator: BudgetIosBudgetNavigator {
    weak var tab: BudgetTabModel?

    func open(step: BudgetStep) { tab?.open(step) }
    func close() { tab?.goBack() }
    func leave() { tab?.goBack() }
    func openUncategorized() { tab?.openUncategorized() }
    func openOperation(operationId: String) { tab?.openOperation(operationId) }
    func openPayment(ruleId: String, date: String) { tab.map { $0.openEntry($0.budget.payment(ruleId: ruleId, date: date)) } }
    func doNewExpense(categoryId: String) { tab?.newExpense(categoryId) }
    func addCategory() { tab?.addsCategory = true }
    func openCategories() { tab?.openCategories() }
    func openCurrency() { tab?.openCurrency() }
    func showMessage(text: String) { tab?.say(text) }
}
