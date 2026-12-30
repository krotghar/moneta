import SwiftUI
import WidgetKit

/// «Свободно» and the overspent money.
struct FreeWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "free", provider: MoneyProvider(turn: .month)) { entry in
            Group {
                if let fill = entry.month?.fill {
                    FreeView(entry: entry).widgetBackground(fill.back)
                } else {
                    FreeView(entry: entry).widgetBackground()
                }
            }
            .widgetURL(AppLink.budget.url)
        }
        .configurationDisplayName("Свободно")
        .description("Свободные деньги и перерасход")
        .supportedFamilies([.systemSmall, .accessoryRectangular])
    }
}

private extension Snapshot.Month {
    /// `nil` — the usual white one: nothing is free, or there is no budget.
    var fill: (back: Color, ink: Color)? {
        guard free != nil, zero != true else { return nil }
        return lacking ? (.overContainer, .onOverContainer) : (.freeContainer, .onFreeContainer)
    }
}

private struct FreeView: View {
    let entry: MoneyEntry
    @Environment(\.widgetFamily) private var family
    @Environment(\.redactionReasons) private var redaction
    @Environment(\.widgetRenderingMode) private var mode

    var body: some View {
        if family == .accessoryRectangular { lock } else { home }
    }

    /// Of the Lock Screen: there is no colour, the word and the sign tell of the lack.
    private var lock: some View {
        VStack(alignment: .leading, spacing: 1) {
            if let month = entry.month, let free = month.free {
                Label(month.lacking ? "Не хватает" : "Свободно", icon: month.lacking ? "error" : "account_balance_wallet", size: 18).font(.subheadline)
                Text(free).font(.title3.weight(.semibold)).monospacedDigit().minimumScaleFactor(0.5).privacySensitive()
            } else {
                Label(entry.month?.spoken ?? "Откройте moneta.", icon: "account_balance_wallet", size: 18).font(.subheadline)
            }
        }
        .lineLimit(1)
        .frame(maxWidth: .infinity, alignment: .leading)
        .widgetAccentable()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken)
    }

    /// What the locked screen hides from the eyes is not said either.
    private var spoken: String {
        redaction.contains(.privacy) ? "Свободно, сумма скрыта" : entry.month?.spoken ?? "Откройте moneta."
    }

    @ViewBuilder private var home: some View {
        if let month = entry.month {
            if let free = month.free {
                // In one tint the system takes the background away.
                let full = mode == .fullColor
                let ink = month.fill.map { full ? $0.ink : .primary }
                VStack(alignment: .leading, spacing: 4) {
                    Caption(text: month.lacking ? "Не хватает" : "Свободно", alarm: month.lacking, ink: month.fill.map { full ? $0.ink : .secondary })
                    Spacer(minLength: 0)
                    Amount(text: free, alarm: month.lacking, ink: ink)
                    if let overspent = month.overspent, !month.lacking { Amount(text: overspent, alarm: true, size: 15, ink: ink) }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(spoken)
            } else {
                Note(title: month.spoken)
            }
        } else {
            Note.openApp
        }
    }
}
