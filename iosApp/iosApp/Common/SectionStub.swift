import SwiftUI

/// The place of a screen that is not made yet.
struct SectionStub: View {
    let title: String

    var body: some View {
        ContentUnavailableView { Label(title, icon: "category", size: 48) }.navigationTitle(title)
    }
}
