import SwiftUI
import WidgetKit

/// «Темп месяца»: what is left, by the day, and the spent money against the passed days.
struct PaceWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "pace", provider: MoneyProvider(turn: .day)) { entry in
            PaceView(entry: entry).widgetBackground().widgetURL(AppLink.budget.url)
        }
        .configurationDisplayName("Темп месяца")
        .description("Сколько осталось и сколько можно тратить в день")
        .supportedFamilies([.systemMedium])
    }
}

private struct PaceView: View {
    let entry: MoneyEntry

    var body: some View {
        if let pace = entry.pace {
            VStack(alignment: .leading, spacing: 0) {
                HStack {
                    Caption(text: "Темп месяца")
                    Spacer()
                    Text(pace.days).font(.system(size: 13)).foregroundStyle(.secondary)
                }
                Spacer(minLength: 2)
                Amount(text: pace.left, alarm: pace.over)
                Text(pace.perDay).font(.system(size: 13)).foregroundStyle(.secondary).privacySensitive()
                Spacer(minLength: 6)
                LevelBar(level: pace.spent, alarm: pace.over, mark: pace.elapsed).privacySensitive()
                Spacer(minLength: 6)
                Text(pace.share).font(.system(size: 13)).foregroundStyle(.secondary).privacySensitive()
            }
            .monospacedDigit()
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(pace.spoken)
        } else if entry.isEmpty {
            Note.openApp
        } else {
            Note(title: "Бюджет не распределён")
        }
    }
}
