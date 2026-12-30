import CoreText
import SwiftUI

/// The icons of Material Symbols Rounded, drawn by name from the font files `MtIcon.kt` uses. The files lie in the app once: the widgets read them from there.
enum MtFont {
    private static let folder: URL = {
        let own = Bundle.main.bundleURL
        let app = own.pathExtension == "appex" ? own.deletingLastPathComponent().deletingLastPathComponent() : own
        return app.appending(path: "compose-resources/composeResources/app.moneta.core.designsystem.resources/font")
    }()

    private static let outlined = descriptor("material_symbols_rounded")
    private static let solid = descriptor("material_symbols_rounded_filled")
    private static let made = NSCache<NSString, UIImage>()

    private static func descriptor(_ file: String) -> CTFontDescriptor? {
        (CTFontManagerCreateFontDescriptorsFromURL(folder.appending(path: "\(file).ttf") as CFURL) as? [CTFontDescriptor])?.first
    }

    /// A template `size` by `size` points; a name the font does not know gives the icon of a category, as in `MtIcon.kt`.
    static func image(_ name: String, size: CGFloat = 24, filled: Bool = false) -> UIImage {
        let key = "\(name)/\(size)/\(filled)" as NSString
        if let image = made.object(forKey: key) { return image }
        let image = draw(name, size: size, filled: filled)
        made.setObject(image, forKey: key)
        return image
    }

    private static func draw(_ name: String, size: CGFloat, filled: Bool) -> UIImage {
        let box = CGSize(width: size, height: size)
        let image = UIGraphicsImageRenderer(size: box).image { renderer in
            guard let descriptor = filled ? solid : outlined else { return }
            let font = CTFontCreateWithFontDescriptor(descriptor, size, nil)
            var line = line(name, font)
            if width(line) > size * 1.5 { line = self.line("category", font) }
            let context = renderer.cgContext
            // The glyphs stand on the baseline and take the whole em: the baseline is the lower edge.
            context.translateBy(x: 0, y: size)
            context.scaleBy(x: 1, y: -1)
            context.textPosition = CGPoint(x: (size - width(line)) / 2, y: 0)
            CTLineDraw(line, context)
        }
        return image.withRenderingMode(.alwaysTemplate)
    }

    private static func line(_ name: String, _ font: CTFont) -> CTLine {
        CTLineCreateWithAttributedString(NSAttributedString(string: name, attributes: [.init(kCTFontAttributeName as String): font]))
    }

    private static func width(_ line: CTLine) -> CGFloat { CTLineGetTypographicBounds(line, nil, nil, nil) }
}

extension Image {
    /// An icon by its name in Material Symbols; decorative, what it means is said by the text next to it.
    init(mt name: String, size: CGFloat = 24, filled: Bool = false) {
        let image = MtFont.image(name, size: size, filled: filled)
        self = Image(decorative: image.cgImage!, scale: image.scale).renderingMode(.template)
    }
}

extension Label where Title == Text, Icon == Image {
    init(_ title: String, icon: String, size: CGFloat = 24) {
        self.init { Text(title) } icon: { Image(mt: icon, size: size) }
    }
}

extension Button where Label == SwiftUI.Label<Text, Image> {
    init(_ title: String, icon: String, role: ButtonRole? = nil, action: @escaping @MainActor () -> Void) {
        self.init(role: role, action: action) { SwiftUI.Label(title, icon: icon) }
    }
}

extension Menu where Label == SwiftUI.Label<Text, Image> {
    init(_ title: String, icon: String, @ViewBuilder content: () -> Content) {
        self.init(content: content) { SwiftUI.Label(title, icon: icon) }
    }
}
