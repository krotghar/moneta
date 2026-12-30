import MonetaCompose
import Observation
import SwiftUI

/// The entry sheet: the bars, the date and the steps are native, the form and the keypad are Compose.
struct EntryView: View {
    @Bindable var model: EntryModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack(path: $model.path) {
            ComposeScreen(model.bar?.title ?? "", model.screen, bottom: model.keypadHeight, ridesKeyboard: model.look == .native)
                .overlay(alignment: .bottom) { keys }
                .animation(.snappy(duration: 0.25), value: model.bar?.keypadVisible)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { bars }
                .navigationDestination(for: EntryModel.Step.self) { step in PickView(title: step.title, screen: model.pick(step), search: model.pick(step).search) }
        }
        .interactiveDismissDisabled(model.bar.map { $0.edited || $0.saving } ?? false)
        .sheet(isPresented: $model.choosingDate) {
            if let bar = model.bar {
                DateSheet(title: "Дата", day: bar.day, last: bar.lastDay, today: model.screen.setToday, pick: model.screen.setDate)
            }
        }
        .alert(model.message ?? "", isPresented: Binding { model.message != nil && !model.closed } set: { if !$0 { model.message = nil } }) {}
        .alert("Новый человек", isPresented: $model.askingPerson) {
            TextField("Имя", text: $model.person)
            Button("Отмена", role: .cancel) {}
            Button("Добавить") { model.screen.addPerson(name: model.person) }
        }
        .onChange(of: model.closed) { dismiss() }
    }

    @ViewBuilder private var keys: some View {
        if model.look == .native {
            NativeKeysBar(bar: model.bar, sign: model.screen.typeSign, save: model.screen.save)
        } else if model.bar?.keypadVisible ?? true {
            // One view for both: a branch of its own would take the controller away from the other.
            KeypadView(
                controller: model.screen.keypad,
                height: model.look == .compact ? OperationsIos.companion.COMPACT_KEYPAD_HEIGHT : BudgetIos.companion.KEYPAD_HEIGHT,
                under: model.look == .compact ? -OperationsIos.companion.COMPACT_KEYPAD_UNDER : 8,
                corner: model.look == .compact ? 14 : 28
            )
            .accessibilitySortPriority(-1)
            .transition(.move(edge: .bottom))
        }
    }

    @ToolbarContentBuilder private var bars: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) {
            Button("Закрыть", icon: "close") { if model.bar?.edited ?? false { model.leaving = true } else { dismiss() } }
                .tint(.primary)
                .disabled(model.bar?.saving ?? false)
                .confirmationDialog("Операция не записана", isPresented: $model.leaving, titleVisibility: .visible) {
                    Button("Не сохранять", role: .destructive) { dismiss() }
                    Button("Продолжить", role: .cancel) {}
                }
        }
        if let bar = model.bar {
            if bar.isEdit {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Сохранить", icon: "check", role: .confirm, action: model.screen.save).disabled(!bar.canSave || bar.saving)
                }
            } else {
                ToolbarItem(placement: .primaryAction) {
                    Button { model.choosingDate = true } label: {
                        HStack(spacing: 5) {
                            Image(mt: "calendar_today", size: 18)
                            Text(bar.dateLabel)
                        }
                        .font(.subheadline.weight(.medium))
                    }
                        .tint(.primary)
                        .accessibilityLabel("Дата, \(bar.dateLabel)")
                }
            }
        }
    }
}

/// Probe: what the system keyboard does not have. It stands on the keyboard, and at the bottom of the sheet without it.
private struct NativeKeysBar: View {
    static let height: CGFloat = 54

    let bar: OperationsIosEntryBar?
    let sign: (Bool) -> Void
    let save: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            if bar?.keypadVisible ?? false {
                key("Плюс", "add") { sign(true) }
                key("Минус", "remove") { sign(false) }
            }
            Spacer()
            Button(action: save) {
                HStack(spacing: 6) {
                    Image(mt: "check", size: 22)
                    Text(bar?.doneLabel ?? "Записать").fontWeight(.semibold)
                }
                .padding(.horizontal, 8)
                .frame(height: 32)
            }
            .buttonStyle(.glassProminent)
            .disabled(!(bar?.canSave ?? false) || (bar?.saving ?? false))
        }
        .padding(.horizontal, 16)
        .frame(height: Self.height)
        .background { Color(.systemGroupedBackground).ignoresSafeArea() }
    }

    private func key(_ label: String, _ symbol: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(mt: symbol, size: 24).frame(width: 44, height: 32) }
            .buttonStyle(.glass)
            .accessibilityLabel(label)
    }
}

@Observable
final class EntryModel {
    enum Step: Hashable {
        case categories, payee, tags

        var title: String {
            switch self {
            case .categories: "Категория"
            case .payee: "Получатель"
            case .tags: "Метки"
            }
        }
    }

    var path: [Step] = []
    var bar: OperationsIosEntryBar?
    var choosingDate = false
    var leaving = false
    var askingPerson = false
    var person = ""
    var message: String?
    var closed = false

    @ObservationIgnored private var picks: [Step: OperationsIosPickScreen] = [:]
    @ObservationIgnored private(set) var screen: OperationsIosEntryScreen!

    var look: OperationsIosEntryLook { bar?.look ?? screen.firstLook }

    var keypadHeight: CGFloat {
        if look == .native { return NativeKeysBar.height }
        guard bar?.keypadVisible ?? true else { return 0 }
        return look == .compact ? OperationsIos.companion.COMPACT_KEYPAD_HEIGHT - OperationsIos.companion.COMPACT_KEYPAD_UNDER : KeypadView.height
    }

    init(operations: OperationsIos, target: any OperationsIosEntryTarget) {
        screen = operations.entry(target: target, navigator: EntryNavigator(model: self))
        screen.onPicked = { [weak self] in self?.path = [] }
    }

    func pick(_ step: Step) -> OperationsIosPickScreen {
        if let made = picks[step] { return made }
        let made = switch step {
        case .categories: screen.categories()
        case .payee: screen.payees()
        case .tags: screen.tags()
        }
        picks[step] = made
        return made
    }

    func open(_ step: Step) {
        picks[step] = nil
        path = [step]
    }
}

private final class EntryNavigator: OperationsIosEntryNavigator {
    private weak var model: EntryModel?

    init(model: EntryModel) { self.model = model }

    func showBar(bar: OperationsIosEntryBar) { model?.bar = bar }
    func openDate() { model?.choosingDate = true }
    func openCategories() { model?.open(.categories) }
    func openPayee() { model?.open(.payee) }
    func openTags() { model?.open(.tags) }
    func askPerson() {
        model?.person = ""
        model?.askingPerson = true
    }
    func showMessage(text: String) { model?.message = text }
    func close() { model?.closed = true }
}

/// A list to choose from in a sheet, with the native search field.
struct PickView: View {
    let title: String
    let screen: IosScreen
    let search: (String) -> Void
    @State private var text = ""

    var body: some View {
        ComposeScreen(title, screen)
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $text, placement: .navigationBarDrawer(displayMode: .always), prompt: "Название")
            .onChange(of: text) { search(text) }
    }
}
