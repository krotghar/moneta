import MonetaCompose
import SwiftUI

/// The two dates of a period of one's own.
struct PeriodSheet: View {
    let request: AnalyticsIosPeriodRequest
    private let last: Date
    @State private var from: Date
    @State private var to: Date
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var textSize

    init(request: AnalyticsIosPeriodRequest) {
        self.request = request
        last = DayPicker.parse(request.last) ?? .now
        _from = State(initialValue: DayPicker.parse(request.from) ?? .now)
        _to = State(initialValue: DayPicker.parse(request.to) ?? .now)
    }

    var body: some View {
        NavigationStack {
            Form {
                DatePicker("С", selection: $from, in: ...last, displayedComponents: .date)
                DatePicker("По", selection: $to, in: ...last, displayedComponents: .date)
            }
            .environment(\.calendar, DayPicker.calendar)
            // The other end moves along, as on Android.
            .onChange(of: from) { if to < from { to = from } }
            .onChange(of: to) { if from > to { from = to } }
            .navigationTitle("Свой период")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Закрыть", systemImage: "xmark") { dismiss() }.tint(.primary) }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Показать", systemImage: "checkmark", role: .confirm) {
                        _ = request.onPick(Self.iso(from), Self.iso(to))
                        dismiss()
                    }
                }
            }
        }
        .presentationBackground(Color(.systemGroupedBackground))
        .presentationDetents(textSize.isAccessibilitySize ? [.large] : [.medium])
    }

    private static func iso(_ date: Date) -> String {
        let day = DayPicker.calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", day.year!, day.month!, day.day!)
    }
}
