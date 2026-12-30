package app.moneta.ios

import app.moneta.feature.analytics.ios.IosAnalyticsNavigator
import app.moneta.feature.analytics.ios.IosReport
import app.moneta.feature.analytics.ios.IosReportKind
import app.moneta.feature.analytics.ios.iosReportScreen

/** The section «Аналитика» for the native shell. */
class AnalyticsIos(moneta: MonetaIos) {
    private val koin = moneta.koin

    /** The root of the tab. */
    fun summary() = IosReport(IosReportKind.Summary)

    /** «Темп месяца». */
    fun pace() = IosReport(IosReportKind.Pace)

    fun screen(report: IosReport, navigator: IosAnalyticsNavigator) = iosReportScreen(koin, report, navigator)
}
