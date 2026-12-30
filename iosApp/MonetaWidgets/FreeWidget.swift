import SwiftUI
import WidgetKit

/// «Свободно» and the overspent money.
struct FreeWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "free", provider: MoneyProvider(turn: .month)) { entry in
            FreeView(entry: entry).widgetBackground().widgetURL(AppLink.budget.url)
        }
        .configurationDisplayName("Свободно")
        .description("Свободные деньги и перерасход")
        .supportedFamilies([.systemSmall])
    }
}

private struct FreeView: View {
    let entry: MoneyEntry

    var body: some View {
        if let month = entry.month {
            if let free = month.free {
                VStack(alignment: .leading, spacing: 4) {
                    Caption(text: month.lacking ? "Не хватает" : "Свободно", alarm: month.lacking)
                    Spacer(minLength: 0)
                    Amount(text: free, alarm: month.lacking)
                    if let overspent = month.overspent, !month.lacking { Amount(text: overspent, alarm: true, size: 15) }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(month.spoken)
            } else {
                Note(title: month.spoken)
            }
        } else {
            Note.openApp
        }
    }
}
