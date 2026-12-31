import SwiftUI
import UIKit

/// The colours of Moneta: the numbers are the ones of `Color.kt`, a test compares them.
extension Color {
    static let main = Color(light: 0x1E6A5A, dark: 0x86D5C0)
    static let onMain = Color(light: 0xFFFFFF, dark: 0x00382E)
    static let budgetOk = Color(light: 0x1E6A5A, dark: 0x86D5C0)
    static let freeContainer = Color(light: 0xB4EEDC, dark: 0x005143)
    static let onFreeContainer = Color(light: 0x00201A, dark: 0xA2F2DC)
    static let overspent = Color(light: 0xBA1A1A, dark: 0xFFB4AB)
    static let overContainer = Color(light: 0xFFDAD6, dark: 0x93000A)
    static let onOverContainer = Color(light: 0x410002, dark: 0xFFDAD6)
    static let warning = Color(light: 0x8A5A00, dark: 0xF3BD4E)
    static let planned = Color(light: 0x9A4A12, dark: 0xFFB68A)
    static let onPlanned = Color(light: 0xFFFFFF, dark: 0x542100)
    static let plannedContainer = Color(light: 0xFFDBC8, dark: 0x773200)
    static let onPlannedContainer = Color(light: 0x331200, dark: 0xFFDBC8)
    static let keyboard = Color(light: 0xD7D9DE, dark: 0x404045)

    init(light: UInt32, dark: UInt32) {
        self.init(UIColor(light: light, dark: dark))
    }
}

extension UIColor {
    /// 0xRRGGBB; what stands above it is left out.
    convenience init(light: UInt32, dark: UInt32) {
        self.init { traits in
            let rgb = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: CGFloat(rgb >> 16 & 0xFF) / 255, green: CGFloat(rgb >> 8 & 0xFF) / 255, blue: CGFloat(rgb & 0xFF) / 255, alpha: 1)
        }
    }
}
