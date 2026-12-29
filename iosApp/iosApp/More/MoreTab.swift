import SwiftUI

/// The root of «Ещё», inside the stack of its tab.
struct MoreTab: View {
    @Environment(Shell.self) private var shell

    var body: some View {
        SectionStub(title: "Ещё")
            .navigationDestination(for: Place.self) { _ in SectionStub(title: "Ещё") }
    }
}
