import MonetaCompose
import SwiftUI

/// The system calendar.
struct DateSheet: View {
    let title: String
    /// The last day to choose; `nil` — any.
    let last: OperationsIosDay?
    /// «Сегодня» of the family, not of the phone.
    let today: (() -> Void)?
    let pick: (Int32, Int32, Int32) -> Void
    @State private var chosen: Date
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var textSize

    init(title: String, day: OperationsIosDay, last: OperationsIosDay? = nil, today: (() -> Void)? = nil, pick: @escaping (Int32, Int32, Int32) -> Void) {
        self.title = title
        self.last = last
        self.today = today
        self.pick = pick
        _chosen = State(initialValue: Self.start(day))
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                DatePicker(title, selection: $chosen, in: .distantPast ... (last.map(Self.start) ?? .distantFuture), displayedComponents: .date)
                    .datePickerStyle(.graphical)
                    .labelsHidden()
                    .environment(\.calendar, DayPicker.calendar)
                if let today {
                    Button("Сегодня") {
                        today()
                        dismiss()
                    }
                    .padding(.vertical, 8)
                }
            }
            .padding(.horizontal)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Закрыть", systemImage: "xmark") { dismiss() }.tint(.primary) }
                // Not at the first change: the wheels of the month and the year change the date too.
                ToolbarItem(placement: .confirmationAction) {
                    Button("Выбрать", systemImage: "checkmark", role: .confirm) {
                        let day = DayPicker.calendar.dateComponents([.year, .month, .day], from: chosen)
                        pick(Int32(day.year!), Int32(day.month!), Int32(day.day!))
                        dismiss()
                    }
                }
            }
        }
        // The calendar does not scroll: with the largest text it needs the whole height.
        .presentationDetents(textSize.isAccessibilitySize ? [.large] : [.fraction(0.6)])
    }

    private static func start(_ day: OperationsIosDay) -> Date {
        DayPicker.calendar.date(from: DateComponents(year: Int(day.year), month: Int(day.month), day: Int(day.day))) ?? .now
    }
}
