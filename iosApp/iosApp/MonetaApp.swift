import MonetaCompose
import SwiftUI

@main
struct MonetaApp: App {
    @State private var shell: Shell
    @State private var family: Family
    @Environment(\.scenePhase) private var phase
    private let failure: String?

    init() {
        // The folder is shared with the widgets. Without it there is nowhere to keep the money: a silent other folder would look like lost data.
        let group = Bundle.main.object(forInfoDictionaryKey: "MonetaAppGroup") as? String ?? ""
        let folder = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)
        let moneta = MonetaIos(directory: folder?.path ?? NSTemporaryDirectory(), version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String)
        failure = folder == nil ? "Нет общей папки \(group)" : moneta.failure
        shell = Shell(moneta: moneta)
        family = Family(moneta: moneta)
    }

    var body: some Scene {
        WindowGroup {
            Group {
                if let failure {
                    ContentUnavailableView("База не открылась", systemImage: "externaldrive.badge.exclamationmark", description: Text(failure))
                } else {
                    RootView().familyShell()
                }
            }
                .environment(shell)
                .environment(family)
                .tint(.accentColor)
                #if BENCH
                .task { await Bench.run(shell) }
                #endif
                .onChange(of: phase, initial: true) { if failure == nil { family.follow(phase) } }
        }
        .backgroundTask(.appRefresh(Refresh.id)) { [moneta = family.moneta] in if failure == nil { await Refresh.run(moneta) } }
    }
}
