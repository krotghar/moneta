import MonetaCompose
import SwiftUI
import WidgetKit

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
                ContentUnavailableView { Label("База не открылась", icon: "error", size: 48) } description: { Text(reason) }
            }
        }
        .backgroundTask(.appRefresh(Refresh.id)) { [result = start.result] in
            if case .opened(_, let family) = result { await Refresh.run(family.moneta) }
        }
    }
}

/// Nothing of the app is made over a database that did not open: a crash at every start would leave only deleting the app with its data.
@MainActor
private final class Start {
    enum Result { case opened(Shell, Family), failed(String) }

    let result: Result
    private let widgets: WidgetsIos?

    init() {
        MenuIconsKt.drawMenuIcons { MtFont.image($0) }
        // The folder is shared with the widgets. Another one in its place would look like lost data.
        guard let folder = SharedFolder.url else {
            result = .failed("Нет общей папки \(SharedFolder.group)")
            widgets = nil
            return
        }
        let moneta = MonetaIos(directory: folder.path, version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String)
        widgets = WidgetsIos(moneta: moneta, shared: folder.path) { WidgetCenter.shared.reloadAllTimelines() }
        if let reason = moneta.failure {
            result = .failed(reason)
        } else {
            let family = Family(moneta: moneta)
            result = .opened(Shell(moneta: moneta), family)
            RunningApp.family = family
            MonetaShortcuts.updateAppShortcutParameters()
        }
    }
}
