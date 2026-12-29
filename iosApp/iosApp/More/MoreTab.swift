import SwiftUI

/// The root of «Ещё», inside the stack of its tab.
struct MoreTab: View {
    @Environment(Shell.self) private var shell

    var body: some View {
        List { NavigationLink(value: Place.sync) { Label("Синхронизация", systemImage: "person.2.fill") } }
            .navigationTitle("Ещё")
            .navigationDestination(for: Place.self) { place in
                switch place {
                case .sync: SyncScreen()
                default: SectionStub(title: "Ещё")
                }
            }
    }
}
