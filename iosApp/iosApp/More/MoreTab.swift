import MonetaCompose
import SwiftUI

/// The root of «Ещё», inside the stack of its tab.
struct MoreTab: View {
    @Environment(Family.self) private var family
    @State private var signIn: SyncIosSignInKind?

    var body: some View {
        List {
            SwiftUI.Section("Семья") {
                NavigationLink(value: Place.sync) { Label("Синхронизация", systemImage: "person.2.fill") }
                if family.state?.place == .inside {
                    Button { signIn = .web } label: { Label("Войти в веб-версию", systemImage: "desktopcomputer") }.tint(.primary)
                    Button { signIn = .assistant } label: { Label("Подключить Claude или Gemini", systemImage: "sparkles") }.tint(.primary)
                }
            }
        }
        .navigationTitle("Ещё")
        .sheet(item: $signIn) { SignInSheet(kind: $0) }
        .navigationDestination(for: Place.self) { place in
            switch place {
            case .sync: SyncScreen()
            default: SectionStub(title: "Ещё")
            }
        }
    }
}

extension SyncIosSignInKind: @retroactive Identifiable {
    public var id: String { name }
}
