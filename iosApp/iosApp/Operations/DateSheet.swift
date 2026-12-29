import MonetaCompose
import SwiftUI

/// The system calendar: a chosen day closes the sheet.
struct DateSheet: View {
    let title: String
    let day: OperationsIosDay
    /// The last day to choose; `nil` — any.
    var last: OperationsIosDay?
    /// «Сегодня» of the family, not of the phone.
    var today: (() -> Void)?
    let pick: (Int32, Int32, Int32) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            DatePicker(title, selection: date, in: .distantPast ... (last.map(Self.start) ?? .distantFuture), displayedComponents: .date)
                .datePickerStyle(.graphical)
                .labelsHidden()
                .environment(\.calendar, Self.calendar)
                .padding(.horizontal)
                .navigationTitle(title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Закрыть", systemImage: "xmark") { dismiss() }.tint(.primary) }
                    if let today {
                        ToolbarItem(placement: .primaryAction) { Button("Сегодня") {
                            today()
                            dismiss()
                        } }
                    }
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
        Binding { Self.start(day) } set: { chosen in
            let day = Self.calendar.dateComponents([.year, .month, .day], from: chosen)
            pick(Int32(day.year!), Int32(day.month!), Int32(day.day!))
            dismiss()
        }
    }
}
