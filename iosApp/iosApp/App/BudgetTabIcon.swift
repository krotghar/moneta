import MonetaCompose
import UIKit

/// The icon of «Бюджет» with the dot of its health. A tab colours its icon in one colour, so with a dot the picture has
/// colours of its own: the icon is painted as the neighbours are.
@MainActor
enum BudgetTabIcon {
    private struct Key: Hashable {
        let light: BudgetLight?
        let chosen: Bool
        let dark: Bool
    }

    private static var made: [Key: UIImage] = [:]
    private static let dot = 9.0
    /// The clear ring that keeps the dot apart from the icon.
    private static let ring = 2.0
    /// Room for the dot on every side: the icon stays in the middle.
    private static let margin = 4.0

    static func image(_ light: BudgetLight?, chosen: Bool, dark: Bool) -> UIImage {
        let key = Key(light: light, chosen: chosen, dark: dark)
        if let image = made[key] { return image }
        let image = make(key)
        made[key] = image
        return image
    }

    private static func make(_ key: Key) -> UIImage {
        guard let light = key.light else { return draw(.black, dot: nil).withRenderingMode(.alwaysTemplate) }
        let traits = UITraitCollection(userInterfaceStyle: key.dark ? .dark : .light)
        // As the glass of the bar shows the tint and the label on the neighbours.
        let icon = (key.chosen ? UIColor(light: 0x176252, dark: 0x84E4CC) : UIColor(light: 0x0E0E0E, dark: 0xFFFFFF)).resolvedColor(with: traits)
        return draw(icon, dot: light.color.resolvedColor(with: traits)).withRenderingMode(.alwaysOriginal)
    }

    private static func draw(_ color: UIColor, dot colorOfDot: UIColor?) -> UIImage {
        // The bar keeps its size at any size of the text.
        let symbol = UIImage(systemName: Section.budget.symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 17, weight: .regular, scale: .large))!
            .withTintColor(color, renderingMode: .alwaysOriginal)
        let size = CGSize(width: symbol.size.width + 2 * margin, height: symbol.size.height + 2 * margin)
        return UIGraphicsImageRenderer(size: size).image { context in
            symbol.draw(at: CGPoint(x: margin, y: margin))
            guard let colorOfDot else { return }
            let place = CGRect(x: size.width - dot, y: 0, width: dot, height: dot)
            context.cgContext.setBlendMode(.clear)
            context.cgContext.fillEllipse(in: place.insetBy(dx: -ring, dy: -ring))
            context.cgContext.setBlendMode(.normal)
            colorOfDot.setFill()
            context.cgContext.fillEllipse(in: place)
        }
    }
}

private extension BudgetLight {
    var color: UIColor {
        switch self {
        case .overspent: .init(light: 0xB25000, dark: 0xFFB340)
        case .short_: .init(light: 0xD70015, dark: 0xFF6961)
        default: .init(light: 0x2B8A4B, dark: 0x62D186)
        }
    }
}

private extension UIColor {
    convenience init(light: UInt32, dark: UInt32) {
        self.init { traits in
            let rgb = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: Double(rgb >> 16 & 0xFF) / 255, green: Double(rgb >> 8 & 0xFF) / 255, blue: Double(rgb & 0xFF) / 255, alpha: 1)
        }
    }
}
