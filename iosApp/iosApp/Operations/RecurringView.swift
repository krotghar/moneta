import MonetaCompose
import SwiftUI

/// «Регулярные платежи»: the rules in force and the finished ones.
struct RecurringView: View {
    let shell: Shell
    @StateObject private var host: ScreenHost<OperationsIosRecurringScreen>

    init(shell: Shell) {
        self.shell = shell
        _host = StateObject(wrappedValue: ScreenHost { shell.operations.recurring { [weak shell] in shell?.showRule($0) } })
    }

    var body: some View {
        ComposeScreen("Регулярные", host.screen)
            .stepTitle()
            .toolbar {
                UndoItem(shell: shell)
                ToolbarItem { Button("Новая регулярная", icon: "add") { shell.newRule() }.tint(.primary) }
            }
    }
}
