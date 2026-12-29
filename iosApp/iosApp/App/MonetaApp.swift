import MonetaCompose
import SwiftUI

@main
struct MonetaApp: App {
    @State private var start = Start()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            switch start.result {
            case .opened(let shell, let family):
                RootView()
                    .familyShell()
                    .environment(shell)
                    .environment(family)
                    .onChange(of: phase, initial: true) { family.follow(phase) }
            case .failed(let reason):
                ContentUnavailableView("База не открылась", systemImage: "externaldrive.badge.exclamationmark", description: Text(reason))
            }
        }
        .backgroundTask(.appRefresh(Refresh.id)) { [result = start.result] in
            if case .opened(_, let family) = result { await Refresh.run(family.moneta) }
        }
    }
}

/// Nothing of the app is made over a database that did not open: a crash at every start would leave only deleting the app with its data.
private final class Start {
    enum Result { case opened(Shell, Family), failed(String) }

    let result: Result

    init() {
        // The folder is shared with the widgets. Another one in its place would look like lost data.
        let group = Bundle.main.object(forInfoDictionaryKey: "MonetaAppGroup") as? String ?? ""
        guard let folder = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group) else {
            result = .failed("Нет общей папки \(group)")
            return
        }
        let moneta = MonetaIos(directory: folder.path, version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String)
        if let reason = moneta.failure { result = .failed(reason) } else { result = .opened(Shell(moneta: moneta), Family(moneta: moneta)) }
    }
}
