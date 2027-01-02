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
    /// Grows to send the list to its anchor.
    var returns = 0

    init(_ title: String, _ screen: IosScreen, bottom: CGFloat = 0, returns: Int = 0) {
        self.title = title
        self.screen = screen
        self.bottom = bottom
        self.returns = returns
    }

    var body: some View {
        ComposeScroll(controller: screen.controller, link: screen.link, bottom: bottom, returns: returns)
            .ignoresSafeArea()
            .background { Color(.systemGroupedBackground).ignoresSafeArea() }
            .navigationTitle(title)
    }
}

extension View {
    /// The name of a tab stands large in the row of its buttons; with the largest text — on a line of its own.
    func tabTitle() -> some View { modifier(BarTitle(inRow: .inlineLarge)) }

    /// A screen deeper in a tab: its name is in the bar, with the largest text — on a line of its own.
    func stepTitle() -> some View { modifier(BarTitle(inRow: .inline)) }
}

private struct BarTitle: ViewModifier {
    let inRow: ToolbarTitleDisplayMode
    @Environment(\.dynamicTypeSize) private var textSize

    func body(content: Content) -> some View {
        content.toolbarTitleDisplayMode(textSize.isAccessibilitySize ? .large : inRow)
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
