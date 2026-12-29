import SwiftUI

/// The root of «Бюджет», inside the stack of its tab.
struct BudgetTab: View {
    @Environment(Shell.self) private var shell

    var body: some View {
        SectionStub(title: "Бюджет")
            .navigationDestination(for: Place.self) { _ in SectionStub(title: "Бюджет") }
    }
}
