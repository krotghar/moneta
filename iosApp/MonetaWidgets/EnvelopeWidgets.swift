import AppIntents
import SwiftUI
import WidgetKit

struct ChooseEnvelope: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Конверт"
    @Parameter(title: "Конверт") var envelope: EnvelopeEntity?
}

/// One envelope and what is left in it.
struct EnvelopeWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "envelope", intent: ChooseEnvelope.self, provider: ChosenProvider()) { entry in
            EnvelopeView(money: entry.money, chosen: entry.choice.envelope?.id).widgetBackground()
        }
        .configurationDisplayName("Конверт")
        .description("Остаток одного конверта")
        .supportedFamilies([.systemSmall, .accessoryCircular])
    }
}

extension Snapshot.Envelope {
    var tint: Color { Color(light: light, dark: dark) }
}

private struct EnvelopeView: View {
    let money: MoneyEntry
    let chosen: String?
    @Environment(\.widgetFamily) private var family
    @Environment(\.redactionReasons) private var redaction

    var body: some View {
        if family == .accessoryCircular { lock } else { home }
    }

    private var shown: (envelope: Snapshot.Envelope, left: Snapshot.Left)? {
        guard let snapshot = money.snapshot, let month = money.month, let envelope = (chosen ?? snapshot.favorites.first).flatMap(snapshot.envelope) else { return nil }
        return month.left[envelope.id].map { (envelope, $0) }
    }

    /// Of the Lock Screen: a ring of what is left.
    @ViewBuilder private var lock: some View {
        if let (envelope, left) = shown {
            Gauge(value: left.over ? 0 : left.level) {} currentValueLabel: {
                VStack(spacing: 0) {
                    Image(systemName: left.over ? "exclamationmark.circle.fill" : envelope.symbol).font(.system(size: 15))
                    Text(left.short ?? "").font(.system(size: 12, weight: .semibold)).monospacedDigit().minimumScaleFactor(0.6).lineLimit(1)
                }
                .privacySensitive()
            }
            .gaugeStyle(.accessoryCircularCapacity)
            .privacySensitive()
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(redaction.contains(.privacy) ? "\(envelope.name), сумма скрыта" : left.spoken)
            .widgetURL(AppLink.envelope(envelope.id).url)
        } else {
            ZStack {
                AccessoryWidgetBackground()
                Image(systemName: "wallet.bifold.fill").font(.system(size: 22))
            }
            .accessibilityLabel("Конверт")
            .widgetURL(AppLink.budget.url)
        }
    }

    @ViewBuilder private var home: some View {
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
                .accessibilityLabel(redaction.contains(.privacy) ? "\(envelope.name), сумма скрыта" : left.spoken)
                .widgetURL(AppLink.envelope(envelope.id).url)
            } else {
                Note(title: "Выберите конверт").widgetURL(AppLink.budget.url)
            }
        } else {
            Note.openApp
        }
    }
}
