import MonetaCompose
import Observation
import SwiftUI

typealias EntryTarget = OperationsIosEntryTarget

/// An open entry sheet.
struct EntrySheet: Identifiable {
    let id = UUID()
    let target: EntryTarget
}

/// The state of the native shell; everything it knows of the money comes from Kotlin.
@Observable
final class Shell {
    enum Section: Hashable { case operations, accounts, budget, analytics, more }

    var section = Section.operations {
        didSet { if section != oldValue { feed.dropUndo() } }
    }
    var entry: EntrySheet?
    var strip: BudgetStrip?
    var undo: String?
    var showsUncategorized = false
    var message: String?

    @ObservationIgnored let moneta = MonetaIos()
    @ObservationIgnored private(set) lazy var feed: OperationsIosFeedScreen = moneta.feed(navigator: FeedNavigator(shell: self)) { Launch.firstRows() }

    @ObservationIgnored private(set) lazy var uncategorized = moneta.uncategorized { [weak self] in self?.entry = EntrySheet(target: $0) }

    init() {
        moneta.observeBudget { [weak self] in self?.strip = $0 }
    }

    func newOperation() { entry = EntrySheet(target: moneta.newOperation) }
}

private final class FeedNavigator: OperationsIosFeedNavigator {
    private weak var shell: Shell?

    init(shell: Shell) { self.shell = shell }

    func openEntry(target: any EntryTarget) { shell?.entry = EntrySheet(target: target) }
    func openUncategorized() { shell?.showsUncategorized = true }
    func showMessage(text: String) { shell?.message = text }
    func showUndo(title: String?) { shell?.undo = title }
}
