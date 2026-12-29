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
    var showsSync = false
    var question: SyncIosQuestion?

    @ObservationIgnored let moneta: MonetaIos
    @ObservationIgnored let screens: SyncIosFamily
    @ObservationIgnored private var parking: UIBackgroundTaskIdentifier = .invalid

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
        guard parking == .invalid else { return }
        var running: IosSharedParking?
        parking = UIApplication.shared.beginBackgroundTask(withName: "sync") { running?.cancel() }
        running = moneta.park { [weak self] in
            DispatchQueue.main.async { self?.parked() }
        }
        Refresh.ask()
    }

    private func parked() {
        guard parking != .invalid else { return }
        UIApplication.shared.endBackgroundTask(parking)
        parking = .invalid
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
        let sync = Holder()
        await withTaskCancellationHandler {
            await withCheckedContinuation { done in
                sync.end = done
                sync.running = moneta.syncInBackground { _ in sync.finish() }
                if Task.isCancelled { sync.cancel() }
            }
        } onCancel: { sync.cancel() }
    }

    /// Ends once, by the synchronization or by iOS taking the time back.
    private final class Holder: @unchecked Sendable {
        private let lock = NSLock()
        var end: CheckedContinuation<Void, Never>?
        var running: IosSharedBackgroundSync?

        func cancel() {
            running?.cancel()
            finish()
        }

        func finish() {
            lock.lock()
            let done = end
            end = nil
            lock.unlock()
            done?.resume()
        }
    }
}
