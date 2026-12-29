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
                ToolbarItem {
                    Button("Поиск", systemImage: "magnifyingglass", action: host.screen.toggleSearch).tint(.primary)
                }
            }
            .plus { nil }
            .navigationDestination(for: Place.self) { place in
                switch place {
                case .uncategorized: UncategorizedView(shell: shell)
                default: SectionStub(title: "Регулярные платежи")
                }
            }
    }
}

private struct UncategorizedView: View {
    let shell: Shell
    @StateObject private var host: ScreenHost<OperationsIosUncategorizedScreen>

    init(shell: Shell) {
        self.shell = shell
        _host = StateObject(wrappedValue: ScreenHost { shell.operations.uncategorized { shell.open($0) } })
    }

    var body: some View {
        ComposeScreen("Без категории", host.screen).plus { nil }
    }
}

private final class FeedNavigator: OperationsIosFeedNavigator {
    private weak var shell: Shell?

    init(shell: Shell) { self.shell = shell }

    func openEntry(target: any OperationsIosEntryTarget) { shell?.open(target) }
    func openUncategorized() { shell?.push(Place.uncategorized) }
    func showMessage(text: String) { shell?.message = text }
}
