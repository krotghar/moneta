import MonetaCompose
import SwiftUI

@main
struct MonetaApp: App {
    @State private var shell = Shell()

    var body: some Scene {
        WindowGroup { 
            RootView()
                .environment(shell)
                .tint(.accentColor)
                #if BENCH
                .task { await Bench.run(shell) }
                #endif
        }
    }
}
