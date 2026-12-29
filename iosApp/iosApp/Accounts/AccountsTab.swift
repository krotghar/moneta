import SwiftUI

/// The root of «Счета», inside the stack of its tab.
struct AccountsTab: View {
    @Environment(Shell.self) private var shell

    var body: some View {
        SectionStub(title: "Счета")
            .plus {
                PlusAction("Новая операция", menu: [
                    .init(title: "Операция", symbol: "list.bullet", run: shell.newOperation),
                ])
            }
            .navigationDestination(for: Place.self) { _ in SectionStub(title: "Счета") }
    }
}
