import AppIntents
import SwiftUI
import WidgetKit

struct ChooseEnvelope: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Конверт"
    @Parameter(title: "Конверт") var envelope: EnvelopeEntity?
}

struct ChooseEnvelopes: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Конверты"
    @Parameter(title: "Конверты", size: [.systemMedium: 4]) var envelopes: [EnvelopeEntity]?
}

/// One envelope and what is left in it.
struct EnvelopeWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "envelope", intent: ChooseEnvelope.self, provider: ChosenProvider()) { entry in
            EnvelopeView(money: entry.money, chosen: entry.choice.envelope?.id).widgetBackground()
        }
        .configurationDisplayName("Конверт")
        .description("Остаток одного конверта")
        .supportedFamilies([.systemSmall])
    }
}

/// Four envelopes and «+».
struct EnvelopesWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "envelopes", intent: ChooseEnvelopes.self, provider: ChosenProvider()) { entry in
            EnvelopesView(money: entry.money, chosen: entry.choice.envelopes?.map(\.id) ?? []).widgetBackground().widgetURL(AppLink.budget.url)
        }
        .configurationDisplayName("Конверты")
        .description("Остатки четырёх конвертов и новая операция")
        .supportedFamilies([.systemMedium])
    }
}

extension Snapshot.Envelope {
    var tint: Color { Color(light: light, dark: dark) }
}

private struct EnvelopeView: View {
    let money: MoneyEntry
    let chosen: String?

    var body: some View {
        if let snapshot = money.snapshot, let month = money.month {
            if month.free == nil {
                Note(title: month.spoken).widgetURL(AppLink.budget.url)
            } else if let envelope = (chosen ?? snapshot.favorites.first).flatMap(snapshot.envelope), let left = month.left[envelope.id] {
                VStack(alignment: .leading, spacing: 8) {
                    Caption(text: envelope.name, symbol: envelope.symbol, tint: envelope.tint)
                    Spacer(minLength: 0)
                    Amount(text: left.amount, alarm: left.over)
                    LevelBar(level: left.over ? 1 : left.level, alarm: left.over).privacySensitive()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(left.spoken)
                .widgetURL(AppLink.envelope(envelope.id).url)
            } else {
                Note(title: "Выберите конверт").widgetURL(AppLink.budget.url)
            }
        } else {
            Note.openApp
        }
    }
}

private struct EnvelopesView: View {
    let money: MoneyEntry
    let chosen: [String]

    var body: some View {
        HStack(spacing: 12) {
            if let snapshot = money.snapshot, let month = money.month {
                let shown = (chosen.isEmpty ? snapshot.favorites : chosen).compactMap(snapshot.envelope).prefix(4)
                if month.free == nil {
                    Note(title: month.spoken)
                } else if shown.isEmpty {
                    Note(title: "Выберите конверты")
                } else {
                    grid(Array(shown), month)
                }
            } else {
                Note.openApp
            }
            Link(destination: AppLink.newExpense(account: nil).url) { PlusSign() }
        }
    }

    private func grid(_ shown: [Snapshot.Envelope], _ month: Snapshot.Month) -> some View {
        Grid(alignment: .leading, horizontalSpacing: 12, verticalSpacing: 14) {
            ForEach(Array(stride(from: 0, to: shown.count, by: 2)), id: \.self) { row in
                GridRow {
                    ForEach(row ..< row + 2, id: \.self) { place in
                        if place < shown.count { cell(shown[place], month.left[shown[place].id]) } else { Color.clear.gridCellUnsizedAxes(.vertical) }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity)
    }

    private func cell(_ envelope: Snapshot.Envelope, _ left: Snapshot.Left?) -> some View {
        Link(destination: AppLink.envelope(envelope.id).url) {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 5) {
                    Image(systemName: envelope.symbol).font(.system(size: 12)).foregroundStyle(envelope.tint)
                    Text(envelope.name).font(.system(size: 14)).foregroundStyle(.secondary).lineLimit(1)
                }
                Amount(text: left?.amount ?? "", alarm: left?.over ?? false, size: 18)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(.rect)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(left?.spoken ?? envelope.name)
        }
    }
}
