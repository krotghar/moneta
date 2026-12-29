import MonetaCompose
import SwiftUI

/// «Регулярные платежи»: the rules in force and the finished ones.
struct RecurringView: View {
    let shell: Shell
    @Environment(\.dynamicTypeSize) private var textSize
    @StateObject private var host: ScreenHost<OperationsIosRecurringScreen>

    init(shell: Shell) {
        self.shell = shell
        _host = StateObject(wrappedValue: ScreenHost { shell.operations.recurring { [weak shell] in shell?.openRule($0) } })
    }

    var body: some View {
        // The system cuts a large title that is too long.
        ComposeScreen(textSize.isAccessibilitySize ? "Регулярные" : "Регулярные платежи", host.screen)
            .toolbar { UndoItem(shell: shell) }
            .plus { PlusAction("Новое правило") { shell.newRule() } }
    }
}
