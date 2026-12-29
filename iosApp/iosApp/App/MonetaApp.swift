import SwiftUI

@main
struct MonetaApp: App {
    @State private var shell = Shell()

    var body: some Scene {
        WindowGroup { RootView().environment(shell) }
    }
}
