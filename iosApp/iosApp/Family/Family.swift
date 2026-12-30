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
    /// The open sheet of «Войти в веб-версию».
    @ObservationIgnored weak var webSignIn: SyncIosSignIn?
    @ObservationIgnored private var joining: BackgroundTime?

    init(moneta: MonetaIos) {
        self.moneta = moneta
        screens = moneta.family
        screens.observe { [weak self] in self?.show($0) }
    }

    private func show(_ state: SyncIosFamilyState) {
        let was = self.state?.place
        self.state = state
        // An app the server calls too old writes nothing by itself.
        if state.place == .outdated, was != .outdated { park() }
        if state.place != .outdated, was == .outdated, UIApplication.shared.applicationState == .active { moneta.start() }
        holdWhileBusy()
    }

    /// Joining goes on when the app is left in the middle of it: it holds its own time, whenever it was started.
    private func holdWhileBusy() {
        guard state?.busy ?? false else {
            joining?.end()
            joining = nil
            return
        }
        if joining?.isOver ?? true { joining = BackgroundTime(named: "family") }
    }

    /// The work of the app runs while the app is on the screen; behind it the waiting edits go out and the file of the shared database is let go.
    func follow(_ phase: ScenePhase) {
        switch phase {
        // The server may take this version again: it is asked, and the work waits for its answer.
        case .active: if state?.place == .outdated { screens.sync() } else { moneta.start() }
        case .background:
            park()
            holdWhileBusy()
            Refresh.ask()
        default: break
        }
    }

    /// A command has written something behind the screen: it goes out, and the widgets learn of it.
    func rest() {
        if UIApplication.shared.applicationState != .active { park() }
    }

    private func park() {
        // Every leaving has a time of its own: the one before may not be over yet.
        let time = BackgroundTime(named: "sync")
        time.parking = moneta.park { DispatchQueue.main.async { time.end() } }
    }
}

/// The time iOS gives the app after it has left the screen.
private final class BackgroundTime {
    private var id = UIBackgroundTaskIdentifier.invalid
    var parking: IosSharedParking?
    var isOver: Bool { id == .invalid }

    init(named name: String) {
        // The end comes from the parking; what cannot be cancelled gives the time back at once, or iOS ends the app.
        id = UIApplication.shared.beginBackgroundTask(withName: name) { [weak self] in
            if let parking = self?.parking { parking.cancel() } else { self?.end() }
        }
    }

    func end() {
        guard id != .invalid else { return }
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
