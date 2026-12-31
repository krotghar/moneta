import MonetaCompose
import Observation
import SwiftUI

/// The sheet of a recurring rule: the bars, the days and the lists are native, the form is Compose.
struct RuleView: View {
    @State private var model: RuleModel
    @StateObject private var host: ScreenHost<OperationsIosRuleScreen>
    @Environment(\.dismiss) private var dismiss

    init(shell: Shell, target: any OperationsIosRuleTarget) {
        let model = RuleModel()
        _model = State(wrappedValue: model)
        _host = StateObject(wrappedValue: ScreenHost { shell.operations.rule(target: target, navigator: RuleNavigator(model: model)) })
    }

    var body: some View {
        NavigationStack(path: $model.path) {
            ComposeScreen(model.bar?.title ?? "", host.screen)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { bars }
                .navigationDestination(for: RuleModel.Step.self) { step in PickStep(step: step, screen: host.screen) }
        }
        .interactiveDismissDisabled(model.bar.map { $0.edited || $0.saving } ?? false)
        .sheet(item: $model.date) { which in
            if let bar = model.bar {
                Group {
                    switch which {
                    case .start: DateSheet(title: "Начало", day: bar.start, pick: host.screen.setStart)
                    case .end: DateSheet(title: "Последний повтор", day: bar.end, pick: host.screen.setEnd)
                    }
                }
                .presentationBackground(Color(.systemGroupedBackground))
            }
        }
        .sheet(isPresented: $model.amount, onDismiss: host.screen.amountClosed) { AmountSheet(model: model, screen: host.screen) }
        .alert(model.message ?? "", isPresented: Binding { model.message != nil } set: { if !$0 { closeMessage() } }) {}
        .onChange(of: model.closed) { if model.message == nil { dismiss() } }
        .onAppear {
            let model = model
            host.screen.onPicked = { [weak model] in model?.path = [] }
        }
    }

    /// A form with nothing to show closes after its message is read.
    private func closeMessage() {
        model.message = nil
        if model.closed { dismiss() }
    }

    @ToolbarContentBuilder private var bars: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) {
            Button("Закрыть", icon: "close") { if model.bar?.edited ?? false { model.leaving = true } else { dismiss() } }
                .tint(.primary)
                .disabled(model.bar?.saving ?? false)
                .asksToLeave(isPresented: $model.leaving) { dismiss() }
        }
        ToolbarItem(placement: .confirmationAction) {
            Button("Сохранить", icon: "check", role: .confirm, action: host.screen.save)
                .disabled(model.bar.map { !$0.canSave || $0.saving } ?? true)
        }
    }

    /// The amount of the rule with its keypad: ✓ keeps what is typed, ✕ and a swipe bring the old amount back.
    private struct AmountSheet: View {
        let model: RuleModel
        let screen: OperationsIosRuleScreen

        var body: some View {
            NavigationStack {
                ComposeView(controller: screen.amount)
                    .background { Color(.systemGroupedBackground).ignoresSafeArea() }
                    .overlay(alignment: .bottom) { KeypadView(controller: screen.amountKeypad).accessibilitySortPriority(-1) }
                    .navigationTitle(model.bar?.amountTitle ?? "")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("Закрыть", icon: "close") { model.amount = false }.tint(.primary)
                        }
                    }
            }
        }
    }

    /// The list is made once, when its step opens.
    private struct PickStep: View {
        let step: RuleModel.Step
        @StateObject private var host: ScreenHost<OperationsIosPickScreen>

        init(step: RuleModel.Step, screen: OperationsIosRuleScreen) {
            self.step = step
            _host = StateObject(wrappedValue: ScreenHost { step == .payee ? screen.payees() : screen.categories() })
        }

        var body: some View { PickView(title: step == .payee ? "Получатель" : "Категория", screen: host.screen, search: host.screen.search) }
    }
}

@Observable
final class RuleModel {
    enum Step: Hashable { case categories, payee }

    enum Day: Identifiable {
        case start, end
        var id: Self { self }
    }

    var path: [Step] = []
    var bar: OperationsIosRuleBar?
    var date: Day?
    var amount = false
    var leaving = false
    var message: String?
    var closed = false
}

private final class RuleNavigator: OperationsIosRuleNavigator {
    private weak var model: RuleModel?

    init(model: RuleModel) { self.model = model }

    func showRuleBar(bar: OperationsIosRuleBar) { model?.bar = bar }
    func openCategories() { model?.path = [.categories] }
    func openPayee() { model?.path = [.payee] }
    func openStart() { model?.date = .start }
    func openEnd() { model?.date = .end }
    func openAmount() { model?.amount = true }
    func closeAmount() { model?.amount = false }
    func showMessage(text: String) { model?.message = text }
    func close() { model?.closed = true }
}
