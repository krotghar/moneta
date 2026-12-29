import SwiftUI

/// The tabs, in their order.
enum Section: Hashable, CaseIterable {
    case operations, accounts, budget, analytics, more

    var title: String {
        switch self {
        case .operations: "Операции"
        case .accounts: "Счета"
        case .budget: "Бюджет"
        case .analytics: "Аналитика"
        case .more: "Ещё"
        }
    }

    var symbol: String {
        switch self {
        case .operations: "list.bullet"
        case .accounts: "creditcard.fill"
        case .budget: "wallet.bifold.fill"
        case .analytics: "chart.bar.fill"
        case .more: "ellipsis"
        }
    }
}

/// The screens one section opens in another: `shell.show(.account(id))`. The section that owns the place builds it in its
/// `navigationDestination(for: Place.self)`. The ids are UUID strings, a month is «2026-12».
/// A screen opened only from its own section needs no place: the section pushes any `Hashable` of its own.
enum Place: Hashable {
    case recurring, uncategorized
    case account(String), debts, person(String)
    case envelope(category: String, month: String?)
    case categories, payees, rates, sync

    var section: Section {
        switch self {
        case .recurring, .uncategorized: .operations
        case .account, .debts, .person: .accounts
        case .envelope: .budget
        case .categories, .payees, .rates, .sync: .more
        }
    }
}

extension EnvironmentValues {
    /// The tab a view belongs to.
    @Entry var section: Section = .operations
}
