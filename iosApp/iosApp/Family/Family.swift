import BackgroundTasks
import MonetaCompose
import Observation
import SwiftUI
import UIKit
import os

/// The family in the native shell: what to show comes from Kotlin, `IosFamily`.
@Observable
final class Family {
    private(set) var state: SyncIosFamilyState?
    var question: SyncIosQuestion?

    @ObservationIgnored let moneta: MonetaIos
    @ObservationIgnored let screens: SyncIosFamily

    init(moneta: MonetaIos) {
        self.moneta = moneta
        screens = moneta.family
        screens.observe { [weak self] in self?.state = $0 }
    }

    /// The work of the app runs while the app is on the screen; behind it the waiting edits go out and the file of the shared database is let go.
    func follow(_ phase: ScenePhase) {
        switch phase {
        case .active: moneta.start()
        case .background: park()
        default: break
        }
    }

    private func park() {
        // Every leaving has a time of its own: the one before may not be over yet.
        let time = BackgroundTime()
        time.id = UIApplication.shared.beginBackgroundTask(withName: "sync") { time.parking?.cancel() }
        time.parking = moneta.park { DispatchQueue.main.async { time.end() } }
        Refresh.ask()
    }
}

/// The time iOS gives the app after it has left the screen.
private final class BackgroundTime {
    var id = UIBackgroundTaskIdentifier.invalid
    var parking: IosSharedParking?

    func end() {
        UIApplication.shared.endBackgroundTask(id)
        id = .invalid
    }
}

/// The synchronization that iOS starts by itself, when it finds the time.
enum Refresh {
    static let id = (Bundle.main.bundleIdentifier ?? "app.moneta") + ".refresh"
    private static let log = Logger(subsystem: "app.moneta", category: "refresh")

    static func ask() {
        let request = BGAppRefreshTaskRequest(identifier: id)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        do { try BGTaskScheduler.shared.submit(request) } catch { log.error("not asked: \(error.localizedDescription, privacy: .public)") }
    }

    static func run(_ moneta: MonetaIos) async {
        ask()
        let running = Running()
        await withTaskCancellationHandler {
            await withCheckedContinuation { done in
                running.set(moneta.syncInBackground { _ in done.resume() })
            }
        } onCancel: { running.cancel() }
    }

    /// iOS may take the time back before the synchronization is known here.
    private final class Running: @unchecked Sendable {
        private let lock = NSLock()
        private var sync: IosSharedBackgroundSync?
        private var cancelled = false

        func set(_ sync: IosSharedBackgroundSync) {
            lock.lock()
            self.sync = sync
            let late = cancelled
            lock.unlock()
            if late { sync.cancel() }
        }

        func cancel() {
            lock.lock()
            cancelled = true
            let running = sync
            lock.unlock()
            running?.cancel()
        }
    }
}
