import MonetaCompose
import SwiftUI

/// The root of «Операции»: the feed.
struct OperationsTab: View {
    @Environment(Shell.self) private var shell

    var body: some View { FeedView(shell: shell) }
}

private struct FeedView: View {
    let shell: Shell
    @Environment(Family.self) private var family
    @StateObject private var host: ScreenHost<OperationsIosFeedScreen>

    init(shell: Shell) {
        self.shell = shell
        _host = StateObject(wrappedValue: ScreenHost { shell.operations.feed(navigator: FeedNavigator(shell: shell)) })
    }

    var body: some View {
        ComposeScreen("Операции", host.screen)
            .toolbar {
                SyncProblemItem(family: family, shell: shell)
                UndoItem(shell: shell)
                ToolbarItemGroup {
                    Button("Поиск", systemImage: "magnifyingglass", action: host.screen.toggleSearch).tint(.primary)
                    Button("Регулярные платежи", systemImage: "repeat") { shell.push(Place.recurring) }.tint(.primary)
                }
            }
            .plus { nil }
            .navigationDestination(for: Place.self) { place in
                switch place {
                case .uncategorized: UncategorizedView(shell: shell)
                default: RecurringView(shell: shell)
                }
            }
    }
}

private struct UncategorizedView: View {
    let shell: Shell
    @State private var choice: Choice
    @StateObject private var host: ScreenHost<OperationsIosUncategorizedScreen>

    init(shell: Shell) {
        self.shell = shell
        let choice = Choice()
        _choice = State(wrappedValue: choice)
        _host = StateObject(wrappedValue: ScreenHost { shell.operations.uncategorized(navigator: UncategorizedNavigator(shell: shell, choice: choice)) })
    }

    var body: some View {
        ComposeScreen("Без категории", host.screen)
            .toolbar { UndoItem(shell: shell) }
            .plus { nil }
            .sheet(item: $choice.operation) { CategorySheet(shell: shell, operation: $0.id) }
    }

    @Observable
    final class Choice {
        struct Operation: Identifiable { let id: String }
        var operation: Operation?
    }
}

/// The categories for one operation of the list.
private struct CategorySheet: View {
    @Environment(\.dismiss) private var dismiss
    @StateObject private var host: ScreenHost<OperationsIosCategoryPickScreen>

    init(shell: Shell, operation: String) {
        let picked = Picked()
        _picked = State(wrappedValue: picked)
        _host = StateObject(wrappedValue: ScreenHost { shell.operations.category(operationId: operation) { picked.done = true } })
    }

    @State private var picked: Picked

    var body: some View {
        NavigationStack {
            PickView(title: "Категория", screen: host.screen, search: host.screen.search)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Закрыть", systemImage: "xmark") { dismiss() }.tint(.primary) }
                }
        }
        .onChange(of: picked.done) { dismiss() }
    }

    @Observable
    final class Picked { var done = false }
}

private final class UncategorizedNavigator: OperationsIosUncategorizedNavigator {
    private weak var shell: Shell?
    private weak var choice: UncategorizedView.Choice?

    init(shell: Shell, choice: UncategorizedView.Choice) {
        self.shell = shell
        self.choice = choice
    }

    func chooseCategory(operationId: String) { choice?.operation = .init(id: operationId) }
    func openOperation(operationId: String) { shell?.editOperation(operationId) }
}

private final class FeedNavigator: OperationsIosFeedNavigator {
    private weak var shell: Shell?

    init(shell: Shell) { self.shell = shell }

    func openEntry(target: any OperationsIosEntryTarget) { shell?.open(target) }
    func openPlanned(planned: DesignsystemIosPlanned) { shell?.openPlanned(planned) }
    func openUncategorized() { shell?.push(Place.uncategorized) }
    func showMessage(text: String) { shell?.message = text }
}
