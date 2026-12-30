import MonetaCompose
import SwiftUI

/// The keypad of a form. Compose tells VoiceOver where its keys are when it lays them out and does not notice that a sheet
/// or an animation has moved the whole of it: once it stands still, a hair of height makes it lay them out anew.
struct KeypadView: View {
    static let height = BudgetIos.companion.KEYPAD_HEIGHT + 8

    let controller: UIViewController
    /// Without the home indicator; 8 points more are under it.
    var height = BudgetIos.companion.KEYPAD_HEIGHT
    /// Room under the keys, over the home indicator.
    var under = 8.0
    /// Stands under the form, not over it: straight, with a line between them.
    var flat = false
    @State private var place = 0.0
    @State private var nudged = false

    var body: some View {
        ComposeView(controller: controller)
            .frame(height: height + (nudged ? 0.4 : 0))
            .padding(.bottom, nudged ? under - 0.4 : under)
            .background {
                if flat {
                    Color.keypadPanel.ignoresSafeArea(edges: .bottom)
                } else {
                    UnevenRoundedRectangle(topLeadingRadius: 28, topTrailingRadius: 28).fill(Color.keyboard).ignoresSafeArea()
                }
            }
            .overlay(alignment: .top) { if flat { Color.keypadEdge.frame(height: 1) } }
            .onGeometryChange(for: Double.self) { $0.frame(in: .global).minY } action: { place = $0 }
            .task(id: place.rounded()) {
                try? await Task.sleep(for: .milliseconds(600))
                if !Task.isCancelled { nudged.toggle() }
            }
    }
}

extension Color {
    static let keyboard = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.17, alpha: 1) : UIColor(red: 0.843, green: 0.851, blue: 0.871, alpha: 1) })
    /// Apart from the cells and the background of a sheet in both themes.
    static let keypadPanel = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.05, alpha: 1) : UIColor(red: 0.8, green: 0.81, blue: 0.835, alpha: 1) })
    static let keypadEdge = Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.35, alpha: 1) : UIColor(red: 0.66, green: 0.67, blue: 0.7, alpha: 1) })
}
