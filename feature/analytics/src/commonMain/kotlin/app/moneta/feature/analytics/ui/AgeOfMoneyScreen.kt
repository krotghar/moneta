package app.moneta.feature.analytics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.report.AGE_OF_MONEY_SPENDS
import app.moneta.core.analytics.report.AgeOfMoneyPoint
import app.moneta.core.analytics.report.AgeOfMoneyReport
import app.moneta.core.analytics.report.ageOfMoney
import app.moneta.core.designsystem.chart.AxisLabel
import app.moneta.core.designsystem.chart.LineChart
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.chart.ScrubTooltip
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.RuMonths

private const val AGE_MONTHS = 12

@Composable
internal fun AgeOfMoneyScreen(nav: ReportNav) {
    val viewModel = reportViewModel("age-of-money", Unit) { book, _, _ -> book.ageOfMoney(AGE_MONTHS) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReportScaffold(
        title = "Возраст денег",
        state = state,
        onBack = nav.back,
        onPeriodChange = null,
        verticalSpacing = 8.dp,
    ) { data ->
        if (data.book.isEmpty) {
            item { NoOperationsNote(nav) }
            return@ReportScaffold
        }
        val report = data.report
        item(key = "head") { AgeHead(report) }
        if (data.book.warnings.isNotEmpty()) item { MissingRatePlate(data.book.warnings.size) }
        if (report.points.count { it.days != null } >= 2) item(key = "chart") { AgeChart(report.points) }
        item(key = "how") { HowItCounts() }
    }
}

/** «34 дня». */
internal fun ageDaysText(days: Int): String = "$days ${ruPlural(days, "день", "дня", "дней")}"

/** «+5 дн. за месяц», «без изменений за месяц». */
internal fun ageChangeText(change: Int): String = when {
    change > 0 -> "+$change дн. за месяц"
    change < 0 -> "−${-change} дн. за месяц"
    else -> "без изменений за месяц"
}

@Composable
private fun AgeHead(report: AgeOfMoneyReport) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    val days = report.current.days
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Деньги лежат до траты в среднем", style = typography.labelMedium, color = colors.onSurfaceVariant)
        if (days == null) {
            Text(
                "Пока не посчитать: нужно хотя бы $AGE_OF_MONEY_SPENDS трат с бюджетных счетов, сейчас ${report.spends}.",
                style = typography.bodyMedium,
                color = colors.onSurface,
                modifier = Modifier.padding(top = 4.dp),
            )
            return@Column
        }
        Text(
            ageDaysText(days),
            style = MonetaTheme.amountTypography.large.copy(fontSize = 36.sp, lineHeight = 44.sp),
            color = colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        report.changeMonth?.let { Text(ageChangeText(it), style = typography.bodySmall, color = colors.onSurfaceVariant) }
    }
}

@Composable
private fun AgeChart(all: List<AgeOfMoneyPoint>) {
    val points = all.dropWhile { it.days == null }
    if (points.size < 2) return
    val values = points.map { it.days?.toLong() }
    val known = values.filterNotNull()
    val range = roundChartRange(minOf(0L, known.min()), known.max(), listOf(5L, 10L, 20L, 50L, 100L))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ChartTitle("Как менялся", "на конец месяца")
        val first = points.first().month
        val last = points.last().month
        LineChart(
            series = listOf(LineSeries(values, MonetaTheme.colors.primary)),
            contentDescription = "Возраст денег в днях с ${RuMonths.lowerNominative(first)} ${first.year} по ${RuMonths.lowerNominative(last)} ${last.year}",
            xLabels = listOf(AxisLabel(0, "${RuMonths.short(first)} ${first.year}"), AxisLabel(points.lastIndex, RuMonths.short(last))),
            height = 124.dp,
            todayIndex = points.lastIndex.takeIf { values.last() != null },
            yMin = range.first,
            yMax = range.last,
            yLabel = { "$it дн." },
            tooltip = { index -> ScrubTooltip(RuMonths.day(points[index].date), listOf(pointText(points[index]))) },
            pointDescription = { index -> "${RuMonths.day(points[index].date)}, ${pointText(points[index])}" },
        )
    }
}

private fun pointText(point: AgeOfMoneyPoint): String = point.days?.let(::ageDaysText) ?: "не посчитать"

@Composable
private fun HowItCounts() {
    MoneyCard {
        Text("Как считается", style = MonetaTheme.typography.titleSmall, color = MonetaTheme.colors.onSurface)
        Text(
            "Каждая трата с бюджетных счетов берёт самые старые деньги из пришедших: доходов, возвратов, переводов со " +
                "счетов вне бюджета и начальных остатков. Возраст — сколько дней эти деньги пролежали; показываем " +
                "среднее по последним $AGE_OF_MONEY_SPENDS тратам. Переводы между бюджетными счетами не считаются, " +
                "валюта — по курсу дня операции.",
            style = MonetaTheme.typography.bodySmall,
            color = MonetaTheme.colors.onSurfaceVariant,
        )
        Text(
            "Больше 30 дней — живёте на деньги прошлого месяца, а не от зарплаты до зарплаты.",
            style = MonetaTheme.typography.bodySmall,
            color = MonetaTheme.colors.onSurfaceVariant,
        )
    }
}
