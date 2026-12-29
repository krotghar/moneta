import SwiftUI

/// The place of a screen that is not made yet.
struct SectionStub: View {
    let title: String

    var body: some View {
        ContentUnavailableView(title, systemImage: "square.dashed").navigationTitle(title)
    }
}
