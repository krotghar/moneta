import MonetaCompose
import SwiftUI

/// «Курсы валют», for `Place.rates`; pulled down, the list loads them anew.
struct RatesView: View {
    let shell: Shell
    @StateObject private var kept: Kept<RatesModel>
    @State private var calculates = false
    @Environment(\.dynamicTypeSize) private var textSize

    init(shell: Shell) {
        self.shell = shell
        _kept = StateObject(wrappedValue: Kept(RatesModel(shell: shell)))
    }

    var body: some View {
        ComposeScreen(textSize.isAccessibilitySize ? "Курсы" : "Курсы валют", kept.value.host.screen)
            .stepTitle()
            .toolbar {
                UndoItem(shell: shell)
                ToolbarItem { Button("Калькулятор валют", icon: "calculate") { calculates = true }.tint(.primary) }
            }
            .onAppear(perform: kept.value.attachRefresh)
            .sheet(isPresented: $calculates) { CalculatorSheet(shell: shell) }
    }
}

private final class RatesModel {
    let host: ScreenHost<CurrencyIosRatesScreen>
    private let refresh = UIRefreshControl()

    init(shell: Shell) {
        host = ScreenHost { MoreIos(moneta: shell.moneta).rates { [weak shell] in shell?.push(MorePlace.rate($0)) } }
        refresh.addAction(UIAction { [weak host] _ in host?.screen.refresh() }, for: .valueChanged)
        host.screen.onRefreshing = { [weak refresh] running in if !running.boolValue { refresh?.endRefreshing() } }
    }

    /// The list is a scroll view of UIKit that `.refreshable` does not know of.
    func attachRefresh() {
        guard let scroll = host.screen.controller.parent?.view as? UIScrollView, scroll.refreshControl !== refresh else { return }
        scroll.refreshControl = refresh
    }
}

/// The history of one currency.
struct RateView: View {
    let shell: Shell
    let currency: String
    @StateObject private var kept: Kept<RateModel>

    init(shell: Shell, currency: String) {
        self.shell = shell
        self.currency = currency
        _kept = StateObject(wrappedValue: Kept(RateModel(shell: shell, currency: currency)))
    }

    var body: some View {
        @Bindable var model = kept.value
        ComposeScreen("\(currency) к драму", model.host.screen)
            .stepTitle()
            .toolbar {
                UndoItem(shell: shell)
                ToolbarItem { Button("Задать курс", icon: "edit") { model.form = RateForm(day: nil) }.tint(.primary) }
            }
            .sheet(item: $model.form) { form in
                PageSheet(onMessageLeft: { shell.message = $0 }) { MoreIos(moneta: shell.moneta).rateForm(currency: currency, day: form.day, host: $0) }
            }
    }
}

private struct RateForm: Identifiable {
    let day: String?
    var id: String { day ?? "" }
}

@Observable
private final class RateModel {
    var form: RateForm?
    @ObservationIgnored private(set) var host: ScreenHost<CurrencyIosRateScreen>!

    init(shell: Shell, currency: String) {
        host = ScreenHost { MoreIos(moneta: shell.moneta).rate(currency: currency) { [weak self] in self?.form = RateForm(day: $0) } }
    }
}

struct CalculatorSheet: View {
    @StateObject private var host: ScreenHost<CurrencyIosCalculatorScreen>
    @Environment(\.dismiss) private var dismiss

    init(shell: Shell) {
        _host = StateObject(wrappedValue: ScreenHost { MoreIos(moneta: shell.moneta).calculator() })
    }

    var body: some View {
        let height = MoreIos.companion.KEYPAD_HEIGHT
        NavigationStack {
            ComposeScreen("Калькулятор валют", host.screen, bottom: height + 8)
                .overlay(alignment: .bottom) { KeypadView(controller: host.screen.keypad, height: height).accessibilitySortPriority(-1) }
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { CloseButton { dismiss() } } }
        }
        .presentationBackground(Color(.systemGroupedBackground))
    }
}
