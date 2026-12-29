import MonetaCompose
import SwiftUI

struct FeedScreen: View {
    @Environment(Shell.self) private var shell
    @State private var searching = false
    @State private var text = ""

    var body: some View {
        @Bindable var shell = shell
        NavigationStack {
            ComposeScroll(controller: shell.feed.controller, link: shell.feed.link)
                .ignoresSafeArea()
                .background(Color(.systemGroupedBackground))
                .navigationTitle("Операции")
                .toolbar {
                    if let undo = shell.undo {
                        ToolbarItem { Button("Вернуть: \(undo)", systemImage: "arrow.uturn.backward", action: shell.feed.undoLast).tint(.primary) }
                        ToolbarSpacer(.fixed)
                    }
                    ToolbarItemGroup {
                        Button("Поиск", systemImage: "magnifyingglass") { searching = true }.tint(.primary)
                    }
                }
                .navigationDestination(isPresented: $shell.showsUncategorized) {
                    ComposeScroll(controller: shell.uncategorized.controller, link: shell.uncategorized.link)
                        .ignoresSafeArea()
                        .background(Color(.systemGroupedBackground))
                        .navigationTitle("Без категории")
                }
                .searchField(shown: $searching, text: $text)
                .onChange(of: text) { shell.feed.search(text: text) }
        }
    }
}

private extension View {
    /// The field is under the title only while it is wanted, as in the mock-up.
    @ViewBuilder func searchField(shown: Binding<Bool>, text: Binding<String>) -> some View {
        if shown.wrappedValue {
            searchable(text: text, isPresented: shown, placement: .navigationBarDrawer(displayMode: .always), prompt: "Название или сумма")
        } else {
            self
        }
    }
}
