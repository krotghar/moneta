import MonetaCompose
import SwiftUI

struct FeedScreen: View {
    @Environment(Shell.self) private var shell

    var body: some View {
        @Bindable var shell = shell
        NavigationStack {
            ComposeScroll(controller: shell.feed.controller, link: shell.feed.link)
                .ignoresSafeArea()
                .background(Color(.systemGroupedBackground))
                .navigationTitle("Операции")
                .navigationDestination(isPresented: $shell.showsUncategorized) {
                    ComposeScroll(controller: shell.uncategorized.controller, link: shell.uncategorized.link)
                        .ignoresSafeArea()
                        .background(Color(.systemGroupedBackground))
                        .navigationTitle("Без категории")
                }
                .toolbar {
                    if let undo = shell.undo {
                        ToolbarItem { Button("Вернуть: \(undo)", systemImage: "arrow.uturn.backward", action: shell.feed.undoLast).tint(.primary) }
                        ToolbarSpacer(.fixed)
                    }
                    ToolbarItem {
                        Button("Поиск", systemImage: "magnifyingglass", action: shell.feed.toggleSearch).tint(.primary)
                    }
                }
        }
    }
}
