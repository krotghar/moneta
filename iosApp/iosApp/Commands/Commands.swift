import AppIntents
import MonetaCompose
import SwiftUI

/// The opened app for the commands that run without its screens.
@MainActor
enum RunningApp {
    static var family: Family?

    /// The family the command may write for; the text says why it may not.
    static func ready() async throws -> Family {
        guard let family else { throw Refusal("Откройте moneta.") }
        // The state comes a moment after the start.
        for _ in 0 ..< 50 where family.state == nil { try await Task.sleep(for: .milliseconds(100)) }
        guard let state = family.state, !state.firstStart else { throw Refusal("Откройте moneta.") }
        if state.place == .outdated { throw Refusal("Нужна новая версия moneta.") }
        // Joining wipes the database: an expense written now would go with it.
        if state.busy { throw Refusal("Идёт обмен с семьёй. Повторите чуть позже.") }
        return family
    }
}

struct Refusal: Error, CustomLocalizedStringResourceConvertible {
    let text: String
    init(_ text: String) { self.text = text }
    var localizedStringResource: LocalizedStringResource { "\(text)" }
}

/// «Запиши трату в moneta.»: asks, then writes without opening the app.
struct RecordExpense: AppIntent {
    static let title: LocalizedStringResource = "Записать трату"
    static let description = IntentDescription("Записывает трату сегодняшним днём со счёта по умолчанию")
    // What is left in the envelope is shown.
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication

    // Both are asked for in `perform`: the question names the currency of the account.
    @Parameter(title: "Сумма") var amount: Double?
    @Parameter(title: "Конверт") var envelope: EnvelopeEntity?

    static var parameterSummary: some ParameterSummary { Summary("Записать \(\.$amount) на \(\.$envelope)") }

    @MainActor func perform() async throws -> some IntentResult & ProvidesDialog & ShowsSnippetView {
        let family = try await RunningApp.ready()
        let writer = QuickExpenseIos(moneta: family.moneta)
        if amount == nil {
            let currency: String = try await withCheckedThrowingContinuation { done in
                writer.currency { done.resume(returning: $0) } onFailed: { done.resume(throwing: Refusal($0)) }
            }
            amount = try await $amount.requestValue("Сколько \(currency)?")
        }
        if envelope == nil { envelope = try await $envelope.requestValue("На что?") }
        guard let amount, let envelope else { throw Refusal("Не записано") }
        let expense: QuickExpense = try await withCheckedThrowingContinuation { done in
            writer.prepare(amount: amount, categoryId: envelope.id) { done.resume(returning: $0) } onFailed: { done.resume(throwing: Refusal($0)) }
        }
        let symbol = envelope.symbol
        try await requestConfirmation(actionName: .add, dialog: "Записать \(expense.spoken) на «\(expense.envelope)», счёт «\(expense.account)»?") { ExpenseCard(expense: expense, symbol: symbol) }
        // Joining may have begun while the question was open.
        _ = try await RunningApp.ready()
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, any Error>) in
            writer.save(expense: expense) { done.resume() } onFailed: { done.resume(throwing: Refusal($0)) }
        }
        family.rest()
        return .result(dialog: "Записано: \(expense.spoken)") { ExpenseCard(expense: expense, symbol: symbol) }
    }
}

/// «Сколько осталось на продукты в moneta.»
struct WhatIsLeft: AppIntent {
    static let title: LocalizedStringResource = "Сколько осталось"
    static let description = IntentDescription("Остаток конверта")
    static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication

    @Parameter(title: "Конверт", requestValueDialog: "В каком конверте?") var envelope: EnvelopeEntity

    static var parameterSummary: some ParameterSummary { Summary("Сколько осталось в \(\.$envelope)") }

    func perform() async throws -> some IntentResult & ProvidesDialog & ReturnsValue<String> {
        guard let snapshot = Snapshot.read(), let month = snapshot.month(at: .now) else { throw Refusal("Откройте moneta.") }
        guard let left = month.left[envelope.id] else { throw Refusal(month.free == nil ? month.spoken : "Нет такого конверта") }
        return .result(value: left.amount, dialog: IntentDialog(full: "\(left.spoken)", supporting: "\(envelope.name): \(left.amount)"))
    }
}

struct MonetaShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: RecordExpense(),
            phrases: ["Запиши трату в \(.applicationName)", "Записать трату в \(.applicationName)", "Запиши на \(\.$envelope) в \(.applicationName)"],
            shortTitle: "Записать трату", systemImageName: "plus"
        )
        AppShortcut(
            intent: WhatIsLeft(),
            phrases: ["Сколько осталось в \(.applicationName)", "Сколько осталось на \(\.$envelope) в \(.applicationName)"],
            shortTitle: "Сколько осталось", systemImageName: "wallet.bifold.fill"
        )
    }
}

private struct ExpenseCard: View {
    let expense: QuickExpense
    let symbol: String?

    var body: some View {
        HStack(spacing: 12) {
            if let symbol { Image(systemName: symbol).font(.title3).foregroundStyle(Color.accentColor) }
            VStack(alignment: .leading, spacing: 2) {
                Text(expense.envelope).font(.headline).lineLimit(2)
                Text(expense.account).foregroundStyle(.secondary).lineLimit(1)
                if let left = expense.left {
                    if expense.over { alarm("перерасход \(left)") } else { Text("останется \(left)").foregroundStyle(.secondary) }
                }
                if let lacking = expense.lacking { alarm("Не хватает \(lacking)") }
            }
            Spacer(minLength: 0)
            Text(expense.amount).font(.headline).fixedSize()
        }
        .font(.subheadline)
        .monospacedDigit()
        .padding()
    }

    private func alarm(_ text: String) -> some View { Label(text, systemImage: "exclamationmark.circle.fill").foregroundStyle(Color.overspent) }
}
