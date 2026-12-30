import Foundation

/// The places the widgets open in the app.
enum AppLink: Equatable {
    case operations, budget, pace
    case envelope(String)
    case account(String)
    /// The entry of an expense, from this account if it is given.
    case newExpense(account: String?)

    private static let scheme = "moneta"

    var url: URL {
        var parts = URLComponents()
        parts.scheme = Self.scheme
        switch self {
        case .operations: parts.host = "operations"
        case .budget: parts.host = "budget"
        case .pace: parts.host = "pace"
        case .envelope(let id): (parts.host, parts.queryItems) = ("envelope", [.init(name: "id", value: id)])
        case .account(let id): (parts.host, parts.queryItems) = ("account", [.init(name: "id", value: id)])
        case .newExpense(let account): (parts.host, parts.queryItems) = ("new", account.map { [.init(name: "id", value: $0)] })
        }
        return parts.url!
    }

    init?(_ url: URL) {
        guard url.scheme == Self.scheme, let parts = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return nil }
        let id = parts.queryItems?.first { $0.name == "id" }?.value.flatMap { UUID(uuidString: $0) == nil ? nil : $0 }
        switch (parts.host, id) {
        case ("operations", _): self = .operations
        case ("budget", _): self = .budget
        case ("pace", _): self = .pace
        case ("envelope", let id?): self = .envelope(id)
        case ("account", let id?): self = .account(id)
        case ("new", _): self = .newExpense(account: id)
        default: return nil
        }
    }
}
