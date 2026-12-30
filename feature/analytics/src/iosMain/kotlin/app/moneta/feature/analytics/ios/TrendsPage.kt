package app.moneta.feature.analytics.ios

import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.report.CategoryTrend
import app.moneta.core.analytics.report.TREND_MONTHS
import app.moneta.core.analytics.report.TrendDirection
import app.moneta.core.analytics.report.TrendsReport
import app.moneta.core.analytics.report.trends
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.feature.analytics.ui.abs
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.whole
import org.koin.core.Koin

internal fun trendsPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, Unit, navigator, { book, period, _ -> book.trends(period, TREND_MONTHS) },
) { data, _, _ ->
    val report = when (val report = data.report) {
        is TrendsReport.NotEnoughHistory -> {
            +ReportItem.Empty("short", "trending_up", "Полных месяцев ${report.fullMonths} из ${report.required}")
            return@ReportPage
        }
        is TrendsReport.Ready -> report
    }
    fun open(id: String) = { navigator.openReport(IosReport(IosReportKind.Category, id)) }
    +ReportItem.Note("window", RuDates.range(report.window.first(), report.window.last()).replaceFirstChar { it.uppercase() } + ", полные месяцы")
    gap("window-gap", 8f)
    (report.rising + report.falling).forEach { trend ->
        +ReportItem.Card("trend-${trend.categoryId.value}", 210f, data.refs.categoryName(trend.categoryId), open(trend.categoryId.text())) {
            Quiet(trendText(trend))
            BarsChart(
                groups = trend.series.map { listOf(it.amount.whole()) },
                labels = trend.series.map { RuDates.monthShort(it.month) },
                colors = listOf(ChartColors.expense),
                selected = null,
                spoken = trend.series.joinToString(", ") { "${RuDates.nominative(it.month)} ${it.amount.text()}" },
                height = 120.dp,
            )
        }
    }
    if (report.withoutTrend.isNotEmpty()) {
        header("flat", "Без явного тренда")
        rows(report.withoutTrend.map { RowUi("flat-${it.value}", data.refs.categoryName(it), sign = data.refs.sign(it), chevron = true, onClick = open(it.text())) })
    }
    if (report.rising.isEmpty() && report.falling.isEmpty() && report.withoutTrend.isEmpty()) +ReportItem.Empty("none", "trending_up", "Расходов нет")
}

/** «Растёт на ≈ 4 200 ֏ в месяц · 5 мес. подряд». */
private fun trendText(trend: CategoryTrend): String {
    val word = if (trend.direction == TrendDirection.RISING) "Растёт" else "Падает"
    val streak = if (trend.streakMonths >= 2) " · ${trend.streakMonths} мес. подряд" else ""
    return "$word на ${nearAmount(trend.slopePerMonth.abs(), AmountSign.None)} в месяц$streak"
}
