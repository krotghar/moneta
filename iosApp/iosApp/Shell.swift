import MonetaCompose
import Observation
import SwiftUI

typealias EntryTarget = OperationsIosEntryTarget

/// An open entry sheet.
struct EntrySheet: Identifiable {
    let id = UUID()
    let model: EntryModel
}

/// The state of the native shell; everything it knows of the money comes from Kotlin.
@Observable
final class Shell {
    enum Section: Hashable { case operations, accounts, budget, analytics, more }

    var section = Section.operations {
        didSet { if section != oldValue { feed.dropUndo() } }
    }
    var entry: EntrySheet?
    @ObservationIgnored private var opened: [EntrySheet] = []
    var strip: BudgetStrip?
    var undo: String?
    var showsUncategorized = false
    var message: String?

    @ObservationIgnored let moneta: MonetaIos
    @ObservationIgnored private(set) lazy var feed: OperationsIosFeedScreen = moneta.feed(navigator: FeedNavigator(shell: self)) { Launch.firstRows() }

    @ObservationIgnored private(set) lazy var uncategorized = moneta.uncategorized { [weak self] in self?.open($0) }

    init(moneta: MonetaIos) {
        self.moneta = moneta
        moneta.observeBudget { [weak self] in self?.strip = $0 }
    }

    func newOperation() { open(moneta.newOperation) }

    func open(_ target: any EntryTarget) {
        let sheet = EntrySheet(model: EntryModel(moneta: moneta, target: target))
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
}

private final class FeedNavigator: OperationsIosFeedNavigator {
    private weak var shell: Shell?

    init(shell: Shell) { self.shell = shell }

    func openEntry(target: any EntryTarget) { shell?.open(target) }
    func openUncategorized() { shell?.showsUncategorized = true }
    func showMessage(text: String) { shell?.message = text }
    func showUndo(title: String?) { shell?.undo = title }
}
