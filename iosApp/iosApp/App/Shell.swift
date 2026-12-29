import MonetaCompose
import Observation
import SwiftUI

/// The state of the native shell; everything it knows of the money comes from Kotlin.
@Observable
final class Shell {
    var section = Section.operations {
        didSet { if section != oldValue { moneta.dropUndo() } }
    }
    /// The stacks of the tabs, without their roots.
    var paths: [Section: NavigationPath] = [:]
    var plus: [Section: PlusAction] = [:]
    private(set) var strip: BudgetStrip?
    /// What the arrow in the bar takes back.
    private(set) var undo: String?
    /// Shown in an alert over everything.
    var message: String?
    /// The open entry sheet.
    var entry: EntrySheet?
    @ObservationIgnored private var opened: [EntrySheet] = []

    @ObservationIgnored let moneta: MonetaIos
    @ObservationIgnored let operations: OperationsIos

    init(moneta: MonetaIos) {
        self.moneta = moneta
        operations = OperationsIos(moneta: moneta)
        moneta.observeBudget { [weak self] in self?.strip = $0 }
        moneta.observeUndo { [weak self] in self?.undo = $0 } onRefused: { [weak self] in self?.message = $0 }
    }

    // MARK: Between the sections

    /// Opens a screen of another section over the root of its tab.
    func show(_ place: Place) {
        section = place.section
        paths[place.section] = NavigationPath([place])
    }

    /// A step deeper in the tab on the screen.
    func push(_ step: some Hashable) {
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

    /// The ids are UUID strings.
    func newOperation(_ kind: OperationsIosEntryKind, account: String? = nil, to: String? = nil, category: String? = nil) {
        open(operations.doNewOperation(kind: kind, accountId: account, toAccountId: to, categoryId: category))
    }

    func editOperation(_ id: String) { open(operations.editOperation(id: id)) }

    func open(_ target: any OperationsIosEntryTarget) {
        let sheet = EntrySheet(model: EntryModel(operations: operations, target: target))
        opened.append(sheet)
        entry = sheet
    }

    /// The sheet has gone: its model goes too, and what it had to say is said here.
    func entryClosed() {
        opened.filter { $0.id != entry?.id }.forEach { sheet in
            sheet.model.screen.dispose()
            if let last = sheet.model.message { message = last }
        }
        opened.removeAll { $0.id != entry?.id }
    }

    /// The menu of the held «+».
    var quickItems: [PlusAction.Item] {
        [
            .init(title: "Расход", symbol: "arrow.up.circle") { self.newOperation(.expense) },
            .init(title: "Доход", symbol: "arrow.down.circle") { self.newOperation(.income) },
            .init(title: "Перевод", symbol: "arrow.left.arrow.right") { self.newOperation(.transfer) },
        ]
    }
}

/// An open entry sheet.
struct EntrySheet: Identifiable {
    let id = UUID()
    let model: EntryModel
}
