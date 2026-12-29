import SwiftUI

/// The root of «Аналитика», inside the stack of its tab.
struct AnalyticsTab: View {
    @Environment(Shell.self) private var shell

    var body: some View {
        SectionStub(title: "Аналитика")
            .navigationDestination(for: Place.self) { _ in SectionStub(title: "Аналитика") }
    }
}
