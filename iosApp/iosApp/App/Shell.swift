import MonetaCompose
import Observation
import SwiftUI

/// The state of the native shell; everything it knows of the money comes from Kotlin.
@Observable
final class Shell {
    var section = Section.operations {
        didSet { if section != oldValue { moneta.dropUndo() } }
    }
    /// How many times a tab was touched again at its root.
    private(set) var returns: [Section: Int] = [:]
    /// The stacks of the tabs, without their roots.
    var paths: [Section: NavigationPath] = [:]
    /// The card of an account on the screen: the strip writes an operation of it.
    @ObservationIgnored var card: (id: String, takesTransfers: () -> Bool)?
    /// The dot on the tab of the budget.
    private(set) var light: BudgetLight?
    /// Payments that wait for «Провести».
    private(set) var awaiting = 0
    /// What the arrow in the bar takes back.
    private(set) var undo: String?
    /// Shown in an alert over everything.
    var message: String?
    /// The open entry sheet.
    var entry: EntrySheet?
    @ObservationIgnored private var opened: [EntrySheet] = []
    /// The open sheet of a recurring rule.
    var rule: RuleSheet?
    /// The open sheet of a planned payment.
    var planned: PlannedSheet?
    /// What its button does once the sheet has gone: another sheet may come next.
    @ObservationIgnored var afterPlanned: (() -> Void)?

    @ObservationIgnored let moneta: MonetaIos
    @ObservationIgnored let operations: OperationsIos
    @ObservationIgnored let reminders: Reminders

    init(moneta: MonetaIos) {
        self.moneta = moneta
        operations = OperationsIos(moneta: moneta)
        reminders = Reminders(moneta: moneta)
        moneta.observeLight { [weak self] in self?.light = $0 }
        moneta.observeAwaiting { [weak self] in self?.awaiting = $0.intValue }
        moneta.observeUndo { [weak self] in self?.undo = $0 } onRefused: { [weak self] in self?.message = $0 }
    }

    // MARK: Between the sections

    /// The tab on the screen touched again: back to its root, from the root — to where its list opens.
    func touchAgain() {
        if paths[section, default: NavigationPath()].isEmpty { returns[section, default: 0] += 1 } else { path(section).wrappedValue = NavigationPath() }
    }

    /// Opens a screen of another section over the root of its tab.
    func show(_ place: Place) {
        moneta.dropUndo()
        section = place.section
        paths[place.section] = NavigationPath([place])
    }

    /// A place asked for outside of the app. A sheet with something typed stays: the user goes on with it.
    func follow(_ link: AppLink) {
        clear { if $0 { self.open(link) } }
    }

    /// Closes what lies over the tabs; `false` — a sheet with something typed or a question stays.
    func clear(then: @escaping (Bool) -> Void) {
        guard let root = UIApplication.shared.connectedScenes.compactMap({ ($0 as? UIWindowScene)?.keyWindow?.rootViewController }).first,
              let sheet = root.presentedViewController else { return then(true) }
        let sheets = sequence(first: sheet, next: \.presentedViewController)
        if sheets.contains(where: { $0.isModalInPresentation || $0 is UIAlertController }) { return then(false) }
        root.dismiss(animated: false) { then(true) }
    }

    private func open(_ link: AppLink) {
        switch link {
        case .operations:
            section = .operations
            paths[.operations] = NavigationPath()
        case .budget:
            section = .budget
            paths[.budget] = NavigationPath()
        case .pace:
            moneta.dropUndo()
            section = .analytics
            paths[.analytics] = NavigationPath([AnalyticsIos(moneta: moneta).pace()])
        case .envelope(let id): show(.envelope(category: id, month: nil))
        case .account(let id): show(.account(id))
        case .newExpense(let account): newOperation(.expense, account: account)
        }
    }

    /// The root of «Ещё».
    func showMore() {
        moneta.dropUndo()
        section = .more
        paths[.more] = NavigationPath()
    }

    /// A step deeper in the tab on the screen.
    func push(_ step: some Hashable) {
        moneta.dropUndo()
        paths[section, default: NavigationPath()].append(step)
    }

    func path(_ section: Section) -> Binding<NavigationPath> {
        Binding { self.paths[section, default: NavigationPath()] } set: { path in
            if path.count != self.paths[section, default: NavigationPath()].count { self.moneta.dropUndo() }
            self.paths[section] = path
        }
    }

    // MARK: The entry, over any section

    func newOperation() { newOperation(.expense) }

    /// «+» of the strip: over the card of an account the form opens with it.
    func newOperationHere() {
        guard let card else { return newOperation() }
        if card.takesTransfers() { newOperation(.transfer, to: card.id) } else { newOperation(.expense, account: card.id) }
    }

    /// The ids are UUID strings.
    func newOperation(_ kind: OperationsIosEntryKind, account: String? = nil, to: String? = nil, category: String? = nil, goal: String? = nil) {
        open(operations.doNewOperation(kind: kind, accountId: account, toAccountId: to, categoryId: category, goalId: goal))
    }

    /// A new debt; `person` — a UUID string, `kind` — GIVE, TAKE or RETURN.
    func newDebt(person: String? = nil, kind: String? = nil) { open(operations.doNewDebt(personId: person, kind: kind)) }

    func editOperation(_ id: String) { open(operations.editOperation(id: id)) }

    func repeatOperation(_ id: String) { open(operations.repeatOf(id: id)) }

    /// Without a question: the arrow of the screen takes it back.
    func deleteOperation(_ id: String) { operations.actions.delete(operationId: id) }

    func topUp(account: String, goal: String) { newOperation(.transfer, to: account, goal: goal) }

    func open(_ target: any OperationsIosEntryTarget) {
        let sheet = EntrySheet(model: EntryModel(operations: operations, target: target))
        opened.append(sheet)
        reminders.formOpened()
        entry = sheet
    }

    // MARK: A recurring rule, over any section

    /// `loan` — the payment of this loan account.
    func newRule(loan: String? = nil) { showRule(operations.doNewRule(loanAccountId: loan)) }

    func newLoanRule(account: String) { newRule(loan: account) }

    /// «Сделать регулярной»: filled from an operation, with the period found by the report.
    func newRule(from operation: String, unit: OperationsIosRuleUnit, step: Int) {
        showRule(operations.ruleFrom(operationId: operation, unit: unit, step: Int32(step)))
    }

    func openRule(_ id: String) { showRule(operations.editRule(id: id)) }

    func showRule(_ target: any OperationsIosRuleTarget) {
        reminders.formOpened()
        rule = RuleSheet(target: target)
    }

    func ruleClosed() { reminders.formClosed() }

    // MARK: A planned payment, over any section

    func openPlanned(_ planned: DesignsystemIosPlanned) { self.planned = PlannedSheet(payment: planned) }

    func openOccurrence(rule: String, date: String) {
        operations.actions.planned(ruleId: rule, date: date) { [weak self] in self?.openPlanned($0) }
    }

    /// «Провести»; the form opens when the payment needs it.
    func postOccurrence(rule: String, date: String) {
        operations.actions.post(ruleId: rule, date: date) { [weak self] in self?.open($0) }
    }

    func plannedClosed() {
        afterPlanned?()
        afterPlanned = nil
        reminders.paymentClosed { [weak self] in self?.entry == nil && self?.rule == nil && self?.planned == nil }
    }

    /// The sheet has gone: its model goes too, and what it had to say is said here.
    func entryClosed() {
        opened.filter { $0.id != entry?.id }.forEach { sheet in
            sheet.model.screen.dispose()
            if let last = sheet.model.message { message = last }
        }
        opened.removeAll { $0.id != entry?.id }
        if entry == nil { reminders.formClosed() }
    }

    /// The menu of the held «+».
    var quickItems: [QuickItem] {
        [
            .init(title: "Расход", symbol: "remove") { self.newOperation(.expense) },
            .init(title: "Доход", symbol: "add") { self.newOperation(.income) },
            .init(title: "Перевод", symbol: "swap_horiz") { self.newOperation(.transfer) },
            .init(title: "Долг", symbol: "handshake") { self.newDebt() },
        ]
    }
}

struct RuleSheet: Identifiable {
    let id = UUID()
    let target: any OperationsIosRuleTarget
}

struct PlannedSheet: Identifiable {
    let payment: DesignsystemIosPlanned
    var id: String { payment.ruleId + payment.date }
}

/// An open entry sheet.
struct EntrySheet: Identifiable {
    let id = UUID()
    let model: EntryModel
}
