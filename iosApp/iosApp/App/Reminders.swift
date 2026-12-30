import MonetaCompose
import Observation
import UIKit
import UserNotifications

typealias ReminderPlan = RemindersReminderPlan

/// The daily «Ждут „Провести“»: what to show and when comes from Kotlin, iOS shows it by itself.
@Observable
final class Reminders: NSObject {
    enum Access { case notAsked, allowed, refused }

    /// `nil` until iOS has told.
    private(set) var access: Access?
    @ObservationIgnored private var plan: ReminderPlan?
    @ObservationIgnored private var source: RemindersIos?
    @ObservationIgnored private var promisedBefore: Int32?
    @ObservationIgnored private let center = UNUserNotificationCenter.current()

    init(moneta: MonetaIos) {
        super.init()
        center.delegate = self
        source = RemindersIos(moneta: moneta) { [weak self] plan in self?.follow(plan) }
        Task { @MainActor in await refresh() }
    }

    /// The user may have changed it in the settings of iOS.
    @MainActor func refresh() async {
        let status = await center.notificationSettings().authorizationStatus
        access = switch status {
        case .notDetermined: .notAsked
        case .denied: .refused
        default: .allowed
        }
    }

    // MARK: Asking

    /// A form that may plan a payment has opened.
    func formOpened() { promisedBefore = promisedBefore ?? plan?.promised }

    /// It has closed. A payment planned there is the moment to ask: there is something to remind of.
    func formClosed() {
        guard let before = promisedBefore else { return }
        promisedBefore = nil
        Task { @MainActor in
            // The saved record comes back from the database.
            try? await Task.sleep(for: .seconds(1))
            if let plan, plan.promised > before { await ask() }
        }
    }

    /// The user has dealt with a waiting payment. A form that has opened instead of its sheet is not covered by the question.
    func paymentClosed(if isFree: @escaping () -> Bool) {
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(1))
            if isFree() { await ask() }
        }
    }

    /// iOS asks once; refused, it is changed in its settings only.
    @MainActor private func ask() async {
        await refresh()
        guard access == .notAsked, plan?.enabled ?? false, UIApplication.shared.applicationState == .active else { return }
        await request()
    }

    @MainActor private func request() async {
        _ = try? await center.requestAuthorization(options: [.alert, .sound])
        await refresh()
        schedule()
    }

    /// The switch of «Ещё» is turned on.
    func turnedOn() {
        Task { @MainActor in
            await refresh()
            switch access {
            case .notAsked: await request()
            case .refused: if let url = URL(string: UIApplication.openNotificationSettingsURLString) { await UIApplication.shared.open(url) }
            default: schedule()
            }
        }
    }

    // MARK: Showing

    private func follow(_ plan: ReminderPlan) {
        self.plan = plan
        schedule()
    }

    private func schedule() {
        guard let plan else { return }
        center.removeAllPendingNotificationRequests()
        if plan.awaiting == 0 || !plan.enabled { center.removeAllDeliveredNotifications() }
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Yerevan") ?? .current
        for reminder in plan.reminders {
            let content = UNMutableNotificationContent()
            content.title = reminder.title
            content.body = reminder.body
            content.sound = .default
            content.threadIdentifier = "awaiting"
            let date = Date(timeIntervalSince1970: TimeInterval(reminder.at))
            let moment = calendar.dateComponents([.calendar, .timeZone, .year, .month, .day, .hour, .minute], from: date)
            center.add(UNNotificationRequest(identifier: reminder.id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: moment, repeats: false)))
        }
    }
}

/// With the handlers and not `async`: iOS needs the answer on the main thread, or it ends the app.
extension Reminders: UNUserNotificationCenterDelegate {
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification, withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void) {
        done([.banner, .list, .sound])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler done: @escaping () -> Void) {
        DispatchQueue.main.async {
            AskedPlace.shared.link = .operations
            done()
        }
    }
}
