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
                .overlay(alignment: .bottom) { if model.bar?.keypadVisible ?? true { keypad.accessibilitySortPriority(-1).transition(.move(edge: .bottom)) } }
                .animation(.snappy(duration: 0.25), value: model.bar?.keypadVisible)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { bars }
                .navigationDestination(for: EntryModel.Step.self) { step in PickView(title: step.title, screen: model.pick(step), search: model.pick(step).search) }
        }
        .interactiveDismissDisabled(model.bar.map { $0.edited || $0.saving } ?? false)
        .sheet(isPresented: $model.choosingDate) { DateSheet(model: model) }
        .alert(model.message ?? "", isPresented: Binding { model.message != nil && !model.closed } set: { if !$0 { model.message = nil } }) {}
        .alert("Новый человек", isPresented: $model.askingPerson) {
            TextField("Имя", text: $model.person)
            Button("Отмена", role: .cancel) {}
            Button("Добавить") { model.screen.addPerson(name: model.person) }
        }
        .onChange(of: model.closed) { dismiss() }
    }

    private var keypad: some View {
        ComposeView(controller: model.screen.keypad)
            .frame(height: model.screen.keypadHeight)
            .padding(.bottom, 8)
            .background { UnevenRoundedRectangle(topLeadingRadius: 28, topTrailingRadius: 28).fill(Color.keyboard).ignoresSafeArea() }
    }

    @ToolbarContentBuilder private var bars: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) {
            Button("Закрыть", systemImage: "xmark") { if model.bar?.edited ?? false { model.leaving = true } else { dismiss() } }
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
                    Button("Сохранить", systemImage: "checkmark", role: .confirm, action: model.screen.save).disabled(!bar.canSave || bar.saving)
                }
            } else {
                ToolbarItem(placement: .primaryAction) {
                    Button { model.choosingDate = true } label: {
                        HStack(spacing: 5) {
                            Image(systemName: "calendar")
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

extension Color {
    static let keyboard = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.17, alpha: 1) : UIColor(red: 0.843, green: 0.851, blue: 0.871, alpha: 1) })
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

    var keypadHeight: CGFloat { bar?.keypadVisible ?? true ? screen.keypadHeight + 8 : 0 }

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

/// The system calendar.
private struct DateSheet: View {
    let model: EntryModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            DatePicker("Дата", selection: date, in: .distantPast ... (model.bar?.lastDay.map(Self.start) ?? .distantFuture), displayedComponents: .date)
                .datePickerStyle(.graphical)
                .labelsHidden()
                .environment(\.calendar, Self.calendar)
                .padding(.horizontal)
                .navigationTitle("Дата")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Закрыть", systemImage: "xmark") { dismiss() } }
                    ToolbarItem(placement: .primaryAction) { Button("Сегодня") {
                        model.screen.setToday()
                        dismiss()
                    } }
                }
        }
        .presentationDetents([.medium])
    }

    /// The days are Gregorian whatever calendar the phone shows.
    private static let calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = .current
        return calendar
    }()

    private static func start(_ day: OperationsIosDay) -> Date {
        calendar.date(from: DateComponents(year: Int(day.year), month: Int(day.month), day: Int(day.day))) ?? .now
    }

    private var date: Binding<Date> {
        Binding {
            model.bar.map { Self.start($0.day) } ?? .now
        } set: { chosen in
            let day = Self.calendar.dateComponents([.year, .month, .day], from: chosen)
            model.screen.setDate(year: Int32(day.year!), month: Int32(day.month!), day: Int32(day.day!))
            dismiss()
        }
    }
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
