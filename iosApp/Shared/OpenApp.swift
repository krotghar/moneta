import AppIntents
import Observation

/// A place asked for by a button outside of the app: iOS brings the app forward and runs the button in it.
@MainActor @Observable
final class AskedPlace {
    static let shared = AskedPlace()
    var link: AppLink?
}

/// «Записать трату» of Control Center: opens the entry.
struct OpenEntry: AppIntent {
    static let title: LocalizedStringResource = "Открыть ввод"
    static let isDiscoverable = false
    static let supportedModes: IntentModes = .foreground

    @MainActor func perform() async throws -> some IntentResult {
        AskedPlace.shared.link = .newExpense(account: nil)
        return .result()
    }
}

/// «+» of the widget «Счёт».
struct NewExpenseFromWidget: AppIntent {
    static let title: LocalizedStringResource = "Новая операция"
    static let isDiscoverable = false
    static let supportedModes: IntentModes = .foreground

    @Parameter(title: "Счёт") var account: String?

    init() {}
    init(account: String?) { self.account = account }

    @MainActor func perform() async throws -> some IntentResult {
        AskedPlace.shared.link = .newExpense(account: account)
        return .result()
    }
}
