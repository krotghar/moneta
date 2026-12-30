package app.moneta.ios

import app.moneta.feature.analytics.ios.IosAnalyticsNavigator
import app.moneta.feature.analytics.ios.IosReport
import app.moneta.feature.analytics.ios.IosReportKind
import app.moneta.feature.analytics.ios.iosReportScreen
import app.moneta.feature.operations.ios.IosRuleTarget
import app.moneta.feature.operations.ios.IosRuleUnit

/** The section «Аналитика» for the native shell. */
class AnalyticsIos(moneta: MonetaIos) {
    private val koin = moneta.koin

    /** The root of the tab. */
    fun summary() = IosReport(IosReportKind.Summary)

    /** «Темп месяца». */
    fun pace() = IosReport(IosReportKind.Pace)

    fun screen(report: IosReport, navigator: IosAnalyticsNavigator) = iosReportScreen(koin, report, navigator)

    /** The rule form filled from an operation; [unit] as the report gives it. */
    fun rule(operationId: String, unit: String): IosRuleTarget =
        IosRuleTarget.FromOperation(operationId, IosRuleUnit.entries.first { it.name.equals(unit, ignoreCase = true) }, 1)
}
