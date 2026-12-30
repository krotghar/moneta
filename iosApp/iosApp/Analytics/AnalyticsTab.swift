import MonetaCompose
import SwiftUI

typealias Report = AnalyticsIosReport

/// The root of «Аналитика», inside the stack of its tab.
struct AnalyticsTab: View {
    @Environment(Shell.self) private var shell

    var body: some View {
        ReportView(shell: shell, report: AnalyticsIos(moneta: shell.moneta).summary())
            // A link of a widget may put another report in the place of the open one: it needs a screen of its own.
            .navigationDestination(for: Report.self) { ReportView(shell: shell, report: $0).id($0) }
    }
}

private struct ReportView: View {
    let shell: Shell
    let report: Report
    @StateObject private var host: ReportHost
    @Environment(\.dynamicTypeSize) private var textSize

    init(shell: Shell, report: Report) {
        self.shell = shell
        self.report = report
        _host = StateObject(wrappedValue: ReportHost(shell: shell, report: report))
    }

    @ViewBuilder var body: some View {
        let screen = ComposeScreen(host.title ?? title, host.screen)
            .toolbar { UndoItem(shell: shell) }
            .sheet(item: $host.period) { PeriodSheet(request: $0.request) }
        if report.kind == .summary { screen.tabTitle() } else { screen.stepTitle() }
    }

    /// The large title does not appear over a name that comes after an empty one.
    private var title: String {
        let known = textSize.isAccessibilitySize ? report.kind.shortTitle : report.kind.title
        return known.isEmpty ? "\u{00A0}" : known
    }
}

/// Keeps a report as long as its view lives, with the name it gets from the data.
private final class ReportHost: ObservableObject {
    let screen: AnalyticsIosReportScreen
    @Published private(set) var title: String?
    @Published var period: PeriodRequest?

    init(shell: Shell, report: Report) {
        let navigator = ReportNavigator(shell: shell)
        screen = AnalyticsIos(moneta: shell.moneta).screen(report: report, navigator: navigator)
        navigator.host = self
        screen.onTitle = { [weak self] in self?.title = $0 }
    }

    deinit { screen.dispose() }
}

private struct PeriodRequest: Identifiable {
    let id = UUID()
    let request: AnalyticsIosPeriodRequest
}

private final class ReportNavigator: AnalyticsIosAnalyticsNavigator {
    private weak var shell: Shell?
    weak var host: ReportHost?

    init(shell: Shell) { self.shell = shell }

    func openReport(report: Report) { shell?.push(report) }
    func openOperation(id: String) { shell?.editOperation(id) }
    func doNewOperation() { shell?.newOperation() }
    func openRule(id: String) { shell?.openRule(id) }
    func choosePeriod(request: AnalyticsIosPeriodRequest) { host?.period = PeriodRequest(request: request) }
    func close() {
        guard let path = shell?.paths[.analytics], !path.isEmpty else { return }
        shell?.paths[.analytics]?.removeLast()
    }

    func makeRegular(operationId: String, unit: String) {
        guard let shell else { return }
        shell.showRule(AnalyticsIos(moneta: shell.moneta).rule(operationId: operationId, unit: unit))
    }
}
