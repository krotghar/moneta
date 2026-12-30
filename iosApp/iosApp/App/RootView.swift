import SwiftUI

struct RootView: View {
    @Environment(Shell.self) private var shell
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        @Bindable var shell = shell
        TabView(selection: section) {
            tab(.operations) { OperationsTab() }.badge(shell.awaiting)
            tab(.accounts) { AccountsTab() }
            tab(.budget) { BudgetTab() }.badge(Int(shell.strip?.overspentCount ?? 0))
            tab(.analytics) { AnalyticsTab() }
            tab(.more) { MoreTab() }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
        .tabViewBottomAccessory { PlusStrip(large: textSize >= .xxLarge) }
        .sheet(item: $shell.entry, onDismiss: shell.entryClosed) { EntryView(model: $0.model) }
        .sheet(item: $shell.planned, onDismiss: shell.plannedClosed) { PlannedView(shell: shell, payment: $0.payment) }
        .sheet(item: $shell.rule, onDismiss: shell.ruleClosed) { RuleView(shell: shell, target: $0.target) }
        .alert(shell.message ?? "", isPresented: Binding { shell.message != nil } set: { if !$0 { shell.message = nil } }) {}
    }

    private func tab(_ section: Section, @ViewBuilder content: @escaping () -> some View) -> some TabContent<Section> {
        Tab(section.title, systemImage: section.symbol, value: section) {
            NavigationStack(path: shell.path(section)) { content() }.environment(\.section, section)
        }
    }

    /// The tab on the screen touched again goes back to its root.
    private var section: Binding<Section> {
        Binding { shell.section } set: { chosen in
            if chosen == shell.section { shell.path(chosen).wrappedValue = NavigationPath() }
            shell.section = chosen
        }
    }
}
