import MonetaCompose
import Observation
import SwiftUI

/// Makes `value` once for a view, as `@StateObject` does: `State` would make it anew with every update of the parent.
final class Kept<Value>: ObservableObject {
    let value: Value

    init(_ value: Value) { self.value = value }
}

/// Takes a screen off the stack when what it shows is gone: only while it is on top, a screen that has been left takes nothing.
final class ScreenExit {
    private let pop: () -> Void
    private var onTop = false
    private var due = false

    init(_ pop: @escaping () -> Void) { self.pop = pop }

    func leave() {
        due = true
        run()
    }

    fileprivate func shown(_ now: Bool) {
        onTop = now
        run()
    }

    private func run() {
        guard onTop, due else { return }
        due = false
        pop()
    }
}

extension View {
    func leaves(_ exit: ScreenExit) -> some View { onAppear { exit.shown(true) }.onDisappear { exit.shown(false) } }
}

/// What the native part of a sheet with a form knows of it.
@Observable
class EditModel {
    var bar: AccountsIosFormBar?
    var date: DateRequest?
    var message: String?
    var leaving = false
    private(set) var closed = false
    @ObservationIgnored private var afterLeaving: () -> Void = {}

    func close() { closed = true }

    /// Leaves the form for `next`, after a question when something typed would be lost.
    func leave(for next: @escaping () -> Void = {}) {
        afterLeaving = next
        if bar?.edited ?? false { leaving = true } else { discard() }
    }

    func discard() {
        afterLeaving()
        close()
    }
}

/// Kotlin keeps the navigator and the model keeps the screen, so the model is held weakly here.
class EditNavigator: AccountsIosFormNavigator {
    private(set) weak var form: EditModel?

    init(_ form: EditModel) { self.form = form }

    func showForm(form bar: AccountsIosFormBar) { form?.bar = bar }
    func openDate(request: AccountsIosDateRequest) { form?.date = DateRequest(request) }
    func showMessage(text: String) { form?.message = text }
    func close() { form?.close() }
}

/// A sheet with a form: ✕ on the left, ✓ on the right, a question before typed text is lost.
struct EditSheet: View {
    @Bindable var model: EditModel
    let screen: IosScreen
    let save: () -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ComposeScreen(model.bar?.title ?? "", screen)
                // The scroll makes room for the keyboard itself: without this the corners of the keyboard show white.
                .ignoresSafeArea(.keyboard)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Закрыть", systemImage: "xmark") { model.leave() }
                            .tint(.primary)
                            .disabled(model.bar?.saving ?? false)
                            .confirmationDialog("Изменения не записаны", isPresented: $model.leaving, titleVisibility: .visible) {
                                Button("Не сохранять", role: .destructive, action: model.discard)
                                Button("Продолжить", role: .cancel) {}
                            }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Сохранить", systemImage: "checkmark", role: .confirm, action: save)
                            .disabled(!(model.bar?.canSave ?? false) || model.bar?.saving ?? false)
                    }
                }
        }
        .presentationBackground(Color(.systemGroupedBackground))
        .interactiveDismissDisabled(model.bar.map { $0.edited || $0.saving } ?? false)
        .sheet(item: $model.date) { DayPicker(request: $0) }
        .alert(model.message ?? "", isPresented: Binding { model.message != nil && !model.closed } set: { if !$0 { model.message = nil } }) {}
        .onChange(of: model.closed) { dismiss() }
    }
}

struct DateRequest: Identifiable {
    let id = UUID()
    let title: String
    let day: Date
    let from: Date?
    let clearLabel: String?
    let pick: (AccountsIosDay?) -> Void

    init(_ request: AccountsIosDateRequest) {
        title = request.title
        day = DayPicker.calendar.date(from: DateComponents(year: Int(request.year), month: Int(request.month), day: Int(request.day))) ?? .now
        from = request.from.flatMap { DayPicker.parse($0) }
        clearLabel = request.clearLabel
        pick = { _ = request.onPick($0) }
    }
}

/// The system calendar.
struct DayPicker: View {
    let request: DateRequest
    @State private var chosen: Date
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var textSize

    /// The days are Gregorian whatever calendar the phone shows.
    static let calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = .current
        return calendar
    }()

    static func parse(_ iso: String) -> Date? {
        let parts = iso.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        return calendar.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2]))
    }

    init(request: DateRequest) {
        self.request = request
        _chosen = State(initialValue: request.day)
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                DatePicker(request.title, selection: $chosen, in: (request.from ?? .distantPast)..., displayedComponents: .date)
                    .datePickerStyle(.graphical)
                    .labelsHidden()
                    .environment(\.calendar, Self.calendar)
                if let clear = request.clearLabel {
                    Button(clear.prefix(1).uppercased() + clear.dropFirst()) { pick(nil) }.padding(.vertical, 8)
                }
            }
            .padding(.horizontal)
            .navigationTitle(request.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Закрыть", systemImage: "xmark") { dismiss() }.tint(.primary) }
                // Not at the first change: the wheels of the month and the year change the date too.
                ToolbarItem(placement: .confirmationAction) { Button("Выбрать", systemImage: "checkmark", role: .confirm) { pick(chosen) } }
            }
        }
        // The calendar does not scroll: with the largest text it needs the whole height.
        .presentationDetents(textSize.isAccessibilitySize ? [.large] : [.fraction(0.6)])
    }

    private func pick(_ date: Date?) {
        request.pick(date.map {
            let day = Self.calendar.dateComponents([.year, .month, .day], from: $0)
            return AccountsIosDay(year: Int32(day.year!), month: Int32(day.month!), day: Int32(day.day!))
        })
        dismiss()
    }
}
