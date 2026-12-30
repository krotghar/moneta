import MonetaCompose
import Observation
import SwiftUI

/// The entry sheet: the bars, the date and the steps are native, the form and the keypad are Compose.
struct EntryView: View {
    @Bindable var model: EntryModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack(path: $model.path) {
            ComposeScreen(model.bar?.title ?? "", model.screen, bottom: model.keypadHeight)
                .overlay(alignment: .bottom) { if model.bar?.keypadVisible ?? true { KeypadView(controller: model.screen.keypad).accessibilitySortPriority(-1).transition(.move(edge: .bottom)) } }
                .overlay(alignment: .bottomTrailing) {
                    if model.screen.keypadLeaves, let bar = model.bar, !bar.keypadVisible, !bar.isEdit {
                        Button(action: model.screen.save) {
                            HStack(spacing: 6) {
                                Image(mt: "check", size: 22)
                                Text(bar.doneLabel).fontWeight(.semibold)
                            }
                            .padding(.horizontal, 8)
                            .frame(height: 36)
                        }
                        .buttonStyle(.glassProminent)
                        .disabled(!bar.canSave || bar.saving)
                        .padding(16)
                    }
                }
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
        .alert("Комментарий", isPresented: $model.askingComment) {
            TextField("", text: $model.comment)
            Button("Отмена", role: .cancel) {}
            Button("Готово") { model.screen.setComment(text: model.comment) }
        }
        .onChange(of: model.closed) { dismiss() }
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
    var askingComment = false
    var comment = ""
    var message: String?
    var closed = false

    @ObservationIgnored private var picks: [Step: OperationsIosPickScreen] = [:]
    @ObservationIgnored private(set) var screen: OperationsIosEntryScreen!

    var keypadHeight: CGFloat { bar?.keypadVisible ?? true ? KeypadView.height : 0 }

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
    func askComment(text: String) {
        model?.comment = text
        model?.askingComment = true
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
