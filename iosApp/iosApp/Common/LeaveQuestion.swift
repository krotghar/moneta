import SwiftUI

/// The words of the question about unsaved changes, the same as `Words` of Kotlin.
enum LeaveQuestion {
    static let title = "Есть несохранённые правки"
    static let stay = "Остаться"
    static let discard = "Не сохранять"
}

extension View {
    /// The question before typed text is lost.
    func asksToLeave(isPresented: Binding<Bool>, discard: @escaping () -> Void) -> some View {
        alert(LeaveQuestion.title, isPresented: isPresented) {
            Button(LeaveQuestion.stay) {}.keyboardShortcut(.defaultAction)
            Button(LeaveQuestion.discard, action: discard)
        }
    }
}
