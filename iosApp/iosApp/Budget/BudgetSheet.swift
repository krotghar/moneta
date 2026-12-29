import MonetaCompose
import Observation
import SwiftUI

/// An open sheet of the budget: its stack, and the entry that may lie over it.
@Observable
final class BudgetSheet: Identifiable {
    let root: BudgetStep
    var path: [BudgetStep] = [] {
        didSet { edited.formIntersection(path + [root]) }
    }
    var message: String?
    var leaving = false
    var entry: EntrySheet?
    private(set) var closed = false
    /// The forms of the stack with something typed.
    private(set) var edited: Set<BudgetStep> = []
    /// A write is under way: the sheet stays until it ends.
    private(set) var saving = false

    @ObservationIgnored fileprivate let navigator = SheetNavigator()
    @ObservationIgnored fileprivate let screen: BudgetIosBudgetScreen
    @ObservationIgnored fileprivate weak var move: BudgetPage?
    @ObservationIgnored private let shell: Shell
    @ObservationIgnored private let budget: BudgetIos
    @ObservationIgnored private var lastEntry: EntrySheet?

    init(shell: Shell, budget: BudgetIos, screen: BudgetIosBudgetScreen, root: BudgetStep) {
        self.shell = shell
        self.budget = budget
        self.screen = screen
        self.root = root
        navigator.sheet = self
    }

    fileprivate func page(_ step: BudgetStep) -> BudgetPage {
        if step.place == .movefrom || step.place == .moveto, let move {
            return move.pick(place: step.place) { [weak self] in self?.path.removeAll { $0 == step } }
        }
        let page = screen.screen(step: step, host: navigator, inSheet: true)
        if step.place == .move { move = page }
        return page
    }

    /// A page that has left the stack may still speak.
    fileprivate func note(_ step: BudgetStep, _ bar: BudgetIosBudgetBar?) {
        guard step == root || path.contains(step) else { return }
        if bar?.edited ?? false { edited.insert(step) } else { edited.remove(step) }
        saving = bar?.saving ?? false
    }

    /// Two quick touches open one page.
    fileprivate func push(_ step: BudgetStep) { if path.last != step { path.append(step) } }

    fileprivate func leave() { closed = true }

    /// A saved form closes the sheet; one opened from the list of the overspent goes back to it.
    fileprivate func close() {
        if root.place == .overspent, !path.isEmpty {
            path = []
            saving = false
        } else { closed = true }
    }

    fileprivate func openEntry(_ target: any OperationsIosEntryTarget) {
        let opened = EntrySheet(model: EntryModel(operations: shell.operations, target: target))
        lastEntry = opened
        entry = opened
    }

    fileprivate func newExpense(_ category: String) {
        openEntry(shell.operations.doNewOperation(kind: .expense, accountId: nil, toAccountId: nil, categoryId: category, goalId: nil))
    }

    fileprivate func openOperation(_ id: String) { openEntry(shell.operations.editOperation(id: id)) }
    fileprivate func openPayment(_ rule: String, _ date: String) { openEntry(budget.payment(ruleId: rule, date: date)) }

    func entryClosed() {
        lastEntry?.model.screen.dispose()
        if let text = lastEntry?.model.message { message = text }
        lastEntry = nil
    }
}

private final class SheetNavigator: BudgetIosBudgetNavigator {
    weak var sheet: BudgetSheet?

    func open(step: BudgetStep) { sheet?.push(step) }
    func close() { sheet?.close() }
    func leave() { sheet?.leave() }
    func openUncategorized() {}
    func openOperation(operationId: String) { sheet?.openOperation(operationId) }
    func openPayment(ruleId: String, date: String) { sheet?.openPayment(ruleId, date) }
    func doNewExpense(categoryId: String) { sheet?.newExpense(categoryId) }
    func showMessage(text: String) { sheet?.message = text }
}

struct BudgetSheetView: View {
    @Bindable var model: BudgetSheet
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack(path: $model.path) {
            PageView(sheet: model, step: model.root)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Закрыть", systemImage: "xmark") { if model.edited.isEmpty { dismiss() } else { model.leaving = true } }
                            .tint(.primary)
                            .disabled(model.saving)
                            .confirmationDialog("Суммы не сохранены", isPresented: $model.leaving, titleVisibility: .visible) {
                                Button("Не сохранять", role: .destructive) { dismiss() }
                                Button("Продолжить", role: .cancel) {}
                            }
                    }
                }
                .navigationDestination(for: BudgetStep.self) { PageView(sheet: model, step: $0) }
        }
        .presentationDetents(short ? [.medium, .large] : [.large])
        .presentationDragIndicator(short ? .visible : .hidden)
        .interactiveDismissDisabled(!model.edited.isEmpty || model.saving)
        .sheet(item: $model.entry, onDismiss: model.entryClosed) { EntryView(model: $0.model) }
        .alert(model.message ?? "", isPresented: Binding { model.message != nil && !model.closed } set: { if !$0 { model.message = nil } }) {}
        .onChange(of: model.closed) { dismiss() }
    }

    private var short: Bool { [.free, .overspent, .expected].contains(model.root.place) && model.path.isEmpty }
}

/// A page of the sheet, with its keypad.
private struct PageView: View {
    let sheet: BudgetSheet
    let step: BudgetStep
    @StateObject private var host: PageHost
    @State private var leaving = false
    @State private var barHeight = 0.0
    /// How many times the page has come to the screen: at first, back from a step, from under another sheet.
    @State private var shown = 0
    @State private var nudged = false

    init(sheet: BudgetSheet, step: BudgetStep) {
        self.sheet = sheet
        self.step = step
        _host = StateObject(wrappedValue: PageHost { sheet.page(step) })
    }

    var body: some View {
        ComposeScreen(host.bar?.title ?? "", host.page, bottom: keypadShown ? KeypadView.height : 0)
            .safeAreaBar(edge: .top) {
                if step.place == .assign {
                    FreeBar(free: host.bar?.free).onGeometryChange(for: Double.self) { $0.size.height } action: { barHeight = $0 }
                }
            }
            .overlay(alignment: .bottom) {
                if keypadShown, let keypad = host.page.keypad {
                    KeypadView(controller: keypad).accessibilitySortPriority(-1).transition(.move(edge: .bottom))
                }
            }
            // The list fills the whole sheet and does not learn of a bar of SwiftUI by itself.
            .task(id: inset) { host.page.controller.parent?.additionalSafeAreaInsets.top = inset }
            .onAppear { shown += 1 }
            .onChange(of: sheet.entry == nil) { shown += 1 }
            // As with the keypad: where the page came to rest VoiceOver learns only when its content moves.
            .task(id: shown) {
                try? await Task.sleep(for: .milliseconds(600))
                if !Task.isCancelled { nudged.toggle() }
            }
            .animation(.snappy(duration: 0.25), value: keypadShown)
            .navigationBarBackButtonHidden(asksBack)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if asksBack {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Назад", systemImage: "chevron.left") { leaving = true }
                            .tint(.primary)
                            .disabled(sheet.saving)
                            .confirmationDialog("Перевод не записан", isPresented: $leaving, titleVisibility: .visible) {
                                Button("Не сохранять", role: .destructive) { sheet.path.removeLast() }
                                Button("Продолжить", role: .cancel) {}
                            }
                    }
                }
                if step.place == .assign {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Сохранить", systemImage: "checkmark", role: .confirm, action: host.page.save)
                            .disabled(!(host.bar?.canSave ?? false) || host.bar?.saving ?? false)
                    }
                }
            }
            .onChange(of: [host.bar?.edited ?? false, host.bar?.saving ?? false], initial: true) { sheet.note(step, host.bar) }
    }

    private var inset: Double { barHeight + (nudged ? 0.4 : 0) }

    /// A move typed over another page: going back would lose it.
    private var asksBack: Bool { step.place == .move && step != sheet.root && (host.bar?.edited ?? false) }

    private var keypadShown: Bool { host.bar?.keypadVisible ?? false }
}

/// The keypad of a form. Compose tells VoiceOver where its keys are when it lays them out and does not notice that a sheet
/// or an animation has moved the whole of it: once it stands still, a hair of height makes it lay them out anew.
private struct KeypadView: View {
    static let height = BudgetIos.companion.KEYPAD_HEIGHT + 8

    let controller: UIViewController
    @State private var place = 0.0
    @State private var nudged = false

    var body: some View {
        ComposeView(controller: controller)
            .frame(height: BudgetIos.companion.KEYPAD_HEIGHT + (nudged ? 0.4 : 0))
            .padding(.bottom, nudged ? 7.6 : 8)
            .background { UnevenRoundedRectangle(topLeadingRadius: 28, topTrailingRadius: 28).fill(Color.keyboard).ignoresSafeArea() }
            .onGeometryChange(for: Double.self) { $0.frame(in: .global).minY } action: { place = $0 }
            .task(id: place.rounded()) {
                try? await Task.sleep(for: .milliseconds(600))
                if !Task.isCancelled { nudged.toggle() }
            }
    }
}

/// What is free to assign, always over the list of «Распределить», with the names of its columns.
private struct FreeBar: View {
    /// The bar is there before the sum is counted: the list starts under it.
    let free: BudgetIosFreeBar?
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        let lacking = free?.lacking ?? false
        VStack(spacing: 4) {
            let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0)) : AnyLayout(HStackLayout())
            layout {
                Text(free?.label ?? " ")
                if !textSize.isAccessibilitySize { Spacer(minLength: 8) }
                HStack(spacing: 4) {
                    if lacking { Image(systemName: "exclamationmark.circle.fill").imageScale(.small) }
                    Text(free?.amount ?? " ").monospacedDigit().contentTransition(.numericText())
                }
                .foregroundStyle(lacking ? Color.overspent : Color.accentColor)
            }
            .font(.headline)
            .lineLimit(1)
            .minimumScaleFactor(0.5)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(free?.spoken ?? "")
            if textSize < .xxLarge {
                HStack(spacing: 10) {
                    Spacer()
                    Text("распределено").frame(width: 104, alignment: .trailing)
                    Text("осталось").frame(width: 92, alignment: .trailing)
                }
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .accessibilityHidden(true)
            }
        }
        .padding(.horizontal, 32)
        .padding(.vertical, 6)
    }
}
