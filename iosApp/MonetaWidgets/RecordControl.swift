import SwiftUI
import WidgetKit

/// «Записать трату» in Control Center, on the Lock Screen and on the action button.
struct RecordControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "record") {
            ControlWidgetButton(action: OpenEntry()) { Label("Записать трату", systemImage: "plus") }
        }
        .displayName("Записать трату")
        .description("Открывает ввод операции")
    }
}

/// The round «+» of the Lock Screen.
struct PlusWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "plus", provider: NothingProvider()) { _ in
            ZStack {
                AccessoryWidgetBackground()
                Image(systemName: "plus").font(.system(size: 26, weight: .semibold)).widgetAccentable()
            }
            .containerBackground(.clear, for: .widget)
            .widgetURL(AppLink.newExpense(account: nil).url)
            .accessibilityLabel("Записать трату")
        }
        .configurationDisplayName("Записать трату")
        .description("Открывает ввод операции")
        .supportedFamilies([.accessoryCircular])
    }
}

private struct NothingEntry: TimelineEntry { let date: Date }

private struct NothingProvider: TimelineProvider {
    func placeholder(in context: Context) -> NothingEntry { NothingEntry(date: .now) }
    func getSnapshot(in context: Context, completion: @escaping (NothingEntry) -> Void) { completion(NothingEntry(date: .now)) }
    func getTimeline(in context: Context, completion: @escaping (Timeline<NothingEntry>) -> Void) { completion(Timeline(entries: [NothingEntry(date: .now)], policy: .never)) }
}
