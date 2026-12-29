import SwiftUI

/// The keypad of a form. Compose tells VoiceOver where its keys are when it lays them out and does not notice that a sheet
/// or an animation has moved the whole of it: once it stands still, a hair of height makes it lay them out anew.
struct KeypadView: View {
    let controller: UIViewController
    /// Without the home indicator; 8 points more are under it.
    let height: Double
    @State private var place = 0.0
    @State private var nudged = false

    var body: some View {
        ComposeView(controller: controller)
            .frame(height: height + (nudged ? 0.4 : 0))
            .padding(.bottom, nudged ? 7.6 : 8)
            .background { UnevenRoundedRectangle(topLeadingRadius: 28, topTrailingRadius: 28).fill(Color.keyboard).ignoresSafeArea() }
            .onGeometryChange(for: Double.self) { $0.frame(in: .global).minY } action: { place = $0 }
            .task(id: place.rounded()) {
                try? await Task.sleep(for: .milliseconds(600))
                if !Task.isCancelled { nudged.toggle() }
            }
    }
}
