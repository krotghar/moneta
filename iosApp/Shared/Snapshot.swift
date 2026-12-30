import Foundation

/// The folder of the app and its widgets.
enum SharedFolder {
    static let group = Bundle.main.object(forInfoDictionaryKey: "MonetaAppGroup") as? String ?? ""
    static var url: URL? { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group) }
}

/// The numbers of the widgets, ready to draw: the app writes them, `WidgetSnapshot.kt` tells what each one is.
/// A new field here is optional: an app just updated still has the old file.
final class Snapshot: Decodable {
    struct Day: Decodable {
        let from: TimeInterval
        let month: Int
        let pace: Pace?
    }

    struct Pace: Decodable {
        let days, left, perDay, share: String
        let spent, elapsed: Double
        let over: Bool
        let spoken: String
    }

    struct Month: Decodable {
        let free: String?
        let lacking: Bool
        let overspent: String?
        let spoken: String
        let left: [String: Left]
        let zero: Bool?
    }

    struct Left: Decodable {
        let amount: String
        /// «64к», for a ring of the Lock Screen.
        let short: String?
        let over: Bool
        let level: Double
        let spoken: String
    }

    struct Envelope: Decodable {
        let id, name: String
        let group: String?
        let symbol: String
        let light, dark: UInt32
    }

    struct Account: Decodable {
        let id, name, symbol, balance, hidden: String
        let negative: Bool
        let spoken: String
    }

    let days: [Day]
    let until: TimeInterval
    let months: [Month]
    let envelopes: [Envelope]
    let favorites: [String]
    /// Of the budget.
    let accounts: [Account]
    let outside: [Account]?
    var allAccounts: [Account] { accounts + (outside ?? []) }

    /// `nil` until the first start of the app, and before the first unlock of the phone.
    static func read() -> Snapshot? {
        guard let url = SharedFolder.url?.appending(path: "widgets/snapshot.json"), let data = try? Data(contentsOf: url) else { return nil }
        return try? JSONDecoder().decode(Snapshot.self, from: data)
    }

    /// The day `date` belongs to; `nil` when the snapshot is too old to know it.
    func day(at date: Date) -> Day? {
        let time = date.timeIntervalSince1970
        return time < until ? days.last { $0.from <= time } ?? days.first : nil
    }

    func month(at date: Date) -> Month? {
        day(at: date).flatMap { months.indices.contains($0.month) ? months[$0.month] : nil }
    }

    func envelope(_ id: String) -> Envelope? { envelopes.first { $0.id == id } }
}
