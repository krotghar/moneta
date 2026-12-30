import MonetaCompose
import SwiftUI

typealias IosScreen = DesignsystemIosScreen

/// Keeps a Kotlin screen as long as its SwiftUI view lives: `@StateObject private var host = ScreenHost { … }`.
final class ScreenHost<Screen: IosScreen>: ObservableObject {
    let screen: Screen

    init(_ make: () -> Screen) { screen = make() }

    deinit { screen.dispose() }
}

/// A Compose screen of a stack or a sheet with a native title over it.
struct ComposeScreen: View {
    let title: String
    let screen: IosScreen
    /// Room at the bottom taken by a native bar over the content.
    var bottom: CGFloat = 0
    /// The bar stands on the system keyboard too, and the keyboard goes when the form is scrolled.
    var ridesKeyboard = false

    init(_ title: String, _ screen: IosScreen, bottom: CGFloat = 0, ridesKeyboard: Bool = false) {
        self.title = title
        self.screen = screen
        self.bottom = bottom
        self.ridesKeyboard = ridesKeyboard
    }

    var body: some View {
        ComposeScroll(controller: screen.controller, link: screen.link, bottom: bottom, ridesKeyboard: ridesKeyboard)
            .ignoresSafeArea()
            .background { Color(.systemGroupedBackground).ignoresSafeArea() }
            .navigationTitle(title)
    }
}

/// The arrow of the bar: takes back what was just done on this screen.
struct UndoItem: ToolbarContent {
    let shell: Shell

    var body: some ToolbarContent {
        if let undo = shell.undo {
            ToolbarItem {
                Button("Вернуть: \(undo)", icon: "undo", action: shell.moneta.undoLast).tint(.primary)
            }
            ToolbarSpacer(.fixed)
        }
    }
}
