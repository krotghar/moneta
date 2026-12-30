import SwiftUI
import WidgetKit

extension Color {
    static let main = Color(light: 0x1E6A5A, dark: 0x6FCFB7)
    static let onMain = Color(light: 0xFFFFFF, dark: 0x00201A)
    static let overspent = Color(light: 0xD70015, dark: 0xFF6961)

    /// 0xRRGGBB; what stands above it is left out.
    init(light: UInt32, dark: UInt32) {
        self.init(UIColor { traits in
            let rgb = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: CGFloat(rgb >> 16 & 0xFF) / 255, green: CGFloat(rgb >> 8 & 0xFF) / 255, blue: CGFloat(rgb & 0xFF) / 255, alpha: 1)
        })
    }
}

/// A sum on one line: it shrinks and is never cut. Overspent money has a sign too, one colour is left of the home screen in one tint.
struct Amount: View {
    let text: String
    var alarm = false
    var size: CGFloat = 27

    var body: some View {
        HStack(spacing: 5) {
            // Its own size: a sign inside of the text does not shrink with it.
            if alarm { Image(mt: "error", size: size > 20 ? size * 0.9 : size * 1.1) }
            Text(text).font(.system(size: size, weight: .semibold)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.4)
        }
            .foregroundStyle(alarm ? Color.overspent : .primary)
            .widgetAccentable()
            .privacySensitive()
    }
}

/// The name above a sum.
struct Caption: View {
    let text: String
    var symbol: String?
    var tint: Color = .secondary
    var alarm = false

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            // The icon has no baseline of its own: a fifth of it goes under the line, as a letter with a tail.
            if let symbol { Image(mt: symbol, size: 20).foregroundStyle(tint).alignmentGuide(.firstTextBaseline) { $0.height * 0.8 } }
            Name(text: text).foregroundStyle(alarm ? Color.overspent : .secondary)
        }
        .font(.system(size: 15, weight: .semibold))
    }
}

/// A name in two lines: it gets smaller rather than breaks inside of a word.
struct Name: View {
    let text: String

    var body: some View {
        let longest = text.split(whereSeparator: \.isWhitespace).max { $0.count < $1.count } ?? ""
        ViewThatFits(in: .horizontal) {
            ForEach([15, 13, 11, 9] as [CGFloat], id: \.self) { size in
                ZStack(alignment: .leading) {
                    Text(longest).fixedSize().hidden()
                    Text(text).lineLimit(2).frame(idealWidth: 0, maxWidth: .infinity, alignment: .leading)
                }
                .font(.system(size: size, weight: .semibold))
            }
        }
    }
}

/// What is left of the money, or what is spent of it; `mark` — the part of the month that has passed.
struct LevelBar: View {
    let level: Double
    var alarm = false
    var mark: Double?

    var body: some View {
        GeometryReader { place in
            ZStack(alignment: .leading) {
                Capsule().fill(.primary.opacity(0.14)).frame(height: 6)
                Capsule().fill(alarm ? Color.overspent : .main).frame(width: place.size.width * min(max(level, 0), 1), height: 6).widgetAccentable()
                if let mark {
                    Capsule().fill(.primary).frame(width: 2.5, height: 14).offset(x: min(place.size.width * mark, place.size.width - 2.5))
                }
            }
            .frame(maxHeight: .infinity)
        }
        .frame(height: 6)
        .accessibilityHidden(true)
    }
}

/// The round «+».
struct PlusSign: View {
    @Environment(\.widgetRenderingMode) private var mode

    var body: some View {
        Group {
            if mode == .fullColor {
                Image(mt: "add", size: 28).foregroundStyle(Color.onMain)
                    .frame(width: 52, height: 52).background(Color.main, in: .circle)
            } else {
                // One tint for all: the sign is cut out of the circle.
                Image(mt: "add_circle", size: 58, filled: true).frame(width: 52, height: 52).widgetAccentable()
            }
        }
        .accessibilityElement()
        .accessibilityLabel("Новая операция")
    }
}

/// Instead of the numbers.
struct Note: View {
    let title: String
    var symbol = "account_balance_wallet"

    var body: some View {
        VStack(alignment: .leading) {
            Image(mt: symbol).foregroundStyle(Color.main).widgetAccentable()
            Spacer(minLength: 4)
            Text(title).font(.system(size: 15, weight: .semibold)).minimumScaleFactor(0.7)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    static var openApp: Note { Note(title: "Откройте moneta.") }
}

extension View {
    func widgetBackground() -> some View { containerBackground(Color(light: 0xFFFFFF, dark: 0x1C1C1E), for: .widget) }
}
