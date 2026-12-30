package app.moneta.feature.analytics.ui.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.report.CapitalReport
import app.moneta.core.analytics.report.CategoriesReport
import app.moneta.core.analytics.report.CategoryShare
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.IncomeExpenseMonth
import app.moneta.core.analytics.report.IncomeExpenseReport
import app.moneta.core.analytics.report.PaceBase
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.report.ReservePoint
import app.moneta.core.analytics.report.capital
import app.moneta.core.analytics.report.categories
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.analytics.report.pace
import app.moneta.core.analytics.report.reserve
import app.moneta.core.designsystem.chart.AxisLabel
import app.moneta.core.designsystem.chart.BarChart
import app.moneta.core.designsystem.chart.BarGroup
import app.moneta.core.designsystem.chart.LineChart
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.chart.ScrubTooltip
import app.moneta.core.designsystem.chart.compactAmountLabel
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.DeltaValue
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.navigation.CurrenciesRoute
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.ui.LegendMark
import app.moneta.feature.analytics.ui.NumberText
import app.moneta.feature.analytics.ui.OverviewLegend
import app.moneta.feature.analytics.ui.categoriesCount
import app.moneta.feature.analytics.ui.comparisonBaseLabel
import app.moneta.feature.analytics.ui.comparisonBaseOptions
import app.moneta.feature.analytics.ui.dayOfMonth
import app.moneta.feature.analytics.ui.monthDayTicks
import app.moneta.feature.analytics.ui.number
import app.moneta.feature.analytics.ui.paceBaseName
import app.moneta.feature.analytics.ui.paceHeadNote
import app.moneta.feature.analytics.ui.paceNoBaseNote
import app.moneta.feature.analytics.ui.percentText
import app.moneta.feature.analytics.ui.reserveMonthsText
import app.moneta.feature.analytics.ui.savingsRateText
import app.moneta.feature.analytics.ui.sign
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.toDeltaValue
import app.moneta.feature.analytics.ui.whole
import kotlin.math.abs
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth

private const val CHART_MONTHS = 6
private const val NOTABLE_CHANGE = 0.15

private class OverviewData(
    val pace: PaceReport,
    val months: IncomeExpenseReport,
    val totals: IncomeExpenseReport,
    val categories: CategoriesReport,
    /** Now, whatever the period: as on the pages of these reports. */
    val reserve: ReservePoint,
    val capital: CapitalReport,
)

private fun overview(book: AnalyticsBook, period: AnalyticsPeriod, base: PaceBase): OverviewData {
    val now = AnalyticsPeriod.Month(book.today.yearMonth)
    val usual = book.categories(period, ComparisonBase.AVERAGE_3)
    return OverviewData(
        pace = book.pace(AnalyticsPeriod.Month(monthOf(period, book.today)), base),
        months = book.incomeExpense(AnalyticsPeriod.Month(windowEnd(period.lastMonth, book.today.yearMonth, CHART_MONTHS)), CHART_MONTHS),
        totals = book.incomeExpense(period, 1),
        categories = if (usual.baseAvailable) usual else book.categories(period, ComparisonBase.PREVIOUS),
        reserve = book.reserve(now).current,
        capital = book.capital(now),
    )
}

/** What was spent of what the envelopes had; `null` — nothing was in them or the budget has not begun. */
internal fun spentShare(pace: PaceReport): Double? {
    val had = pace.envelopes.sumOf { it.budget.amountMinor }
    return if (had > 0) pace.envelopes.sumOf { it.spent.amountMinor }.toDouble() / had else null
}

@Composable
internal fun OverviewReport(host: WideHost) {
    val viewModel = reportViewModel("wide-overview", PaceBase.PREVIOUS_MONTH) { book, period, base -> overview(book, period, base) }
    fun setBase(base: PaceBase) = viewModel.updateParams { base }
    WideReady(viewModel) { data ->
        BoxWithConstraints {
            // The charts stay side by side with the card open: or the clicked category would leave its place.
            val chartsBeside = maxWidth > 640.dp
            val two = maxWidth > 820.dp
            val large = LocalWindowLayout.current.size == WideSize.ExtraLarge
            WideScroll {
                RatePlate(data, data.book.warnings + data.report.capital.warnings, host)
                Facts(data.report, data.period, host)
                val chart = if (large) 230.dp else 190.dp
                if (chartsBeside) {
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                        PaceChartCard(data.report.pace, data.book.historyStart, chart, ::setBase, Modifier.weight(1f).fillMaxHeight())
                        // As tall as the pace with its switch.
                        MonthsChartCard(data, chart + denseHeight(30.dp) + 20.dp, host, Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    PaceChartCard(data.report.pace, data.book.historyStart, chart, ::setBase)
                    MonthsChartCard(data, chart, host)
                }
                CategoriesBlock(data, two, if (large) 11 else 8, host)
            }
        }
    }
}

/** The plate about [warnings] over a report. */
@Composable
internal fun RatePlate(data: ReportData<*>, warnings: List<AnalyticsWarning>, host: WideHost, modifier: Modifier = Modifier) =
    WideRatePlate(missingRateLines(warnings, data.refs, data.today, CurrencyCode::sign), { host.open(CurrenciesRoute) }, modifier)

/** Narrower than this the four facts go two in a row. */
private val FactsInRow = 760.dp

@Composable
private fun Facts(report: OverviewData, period: AnalyticsPeriod, host: WideHost) {
    val share = spentShare(report.pace)
    val had = report.pace.envelopes.sumOf { it.budget.amountMinor }
    val spent = report.pace.envelopes.sumOf { it.spent.amountMinor }
    val totals = report.totals.totals
    val currency = report.pace.spent.currency
    fun money(minor: Long) = Money(minor, currency).number(AmountSign.Auto)
    val facts = listOf<@Composable RowScope.() -> Unit>({
        Fact(
            if (period is AnalyticsPeriod.Month) "Потрачено из конвертов" else "Из конвертов за ${RuMonths.lowerNominative(report.pace.month)}",
            share?.let(::percentText) ?: "—",
            when {
                report.pace.envelopes.isEmpty() -> "бюджет ещё не начат"
                had <= 0 -> "${money(spent)}, а в конвертах пусто"
                else -> "${money(spent)} из ${money(had)}"
            },
        ) { host.openReport(WideReport.PlanFact) }
    }, {
        Fact(
            "Норма сбережений",
            totals.savingsRate?.let(::savingsRateText) ?: "—",
            if (totals.savingsRate == null) "доходов пока нет" else "${totals.savings.number(AmountSign.Explicit)} после расходов",
        ) { host.openReport(WideReport.IncomeExpense) }
    }, {
        Fact("Без доходов хватит на", report.reserve.months?.let(::reserveMonthsText) ?: "—", "накопления вне бюджета") {
            host.openReport(WideReport.Reserve)
        }
    }, {
        Fact("Всего денег", compactAmountLabel(report.capital.total.whole()) + " ${currency.sign()}", "сейчас, со вкладами и кредитами") {
            host.openReport(WideReport.Capital)
        }
    })
    BoxWithConstraints {
        // Beside an open card four in a row cut their numbers.
        val rows = facts.chunked(if (maxWidth < FactsInRow) 2 else facts.size)
        Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
            rows.forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(CardGap)) { row.forEach { it() } } }
        }
    }
}

@Composable
private fun RowScope.Fact(title: String, value: String, note: String, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        WideNote(title, maxLines = 1)
        NumberText(value, style = MonetaTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold))
        WideNote(note, maxLines = 1)
    }
}

@Composable
private fun PaceChartCard(report: PaceReport, historyStart: LocalDate?, height: Dp, onBase: (PaceBase) -> Unit, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    val expense = MonetaTheme.extendedColors.chartExpense
    val days = maxOf(report.month.lastDay.day, report.baseCumulative.size)
    val hasBase = report.baseMonthsUsed > 0
    val baseName = paceBaseName(report.month, report.base, report.baseMonthsUsed)
    fun lines(index: Int): List<String> = listOfNotNull(
        report.cumulative.getOrNull(index)?.let { "${RuMonths.lowerNominative(report.month)} ${it.text()}" },
        report.baseCumulative.getOrNull(index)?.takeIf { hasBase }?.let { "$baseName ${it.text()}" },
    )
    WideCard("Темп месяца", modifier, note = RuMonths.lowerNominative(report.month)) {
        WideFigure(report.spent.text())
        WideNote(paceHeadNote(report) ?: paceNoBaseNote(report, historyStart).orEmpty())
        WideTabs(
            comparisonBaseOptions(AnalyticsPeriod.Month(report.month)),
            report.base.ordinal,
            { index -> onBase(PaceBase.entries[index]) },
            Modifier.padding(vertical = 8.dp),
        )
        LineChart(
            series = listOfNotNull(
                LineSeries(List(days) { report.cumulative.getOrNull(it)?.whole() }, expense),
                LineSeries(List(days) { report.baseCumulative.getOrNull(it)?.whole() }, colors.outline, dashed = true, width = 1.5.dp).takeIf { hasBase },
            ),
            contentDescription = "Расходы нарастающим итогом: ${RuMonths.lowerNominative(report.month)}",
            xLabels = monthDayTicks(days).map { AxisLabel(it, "${it + 1}") },
            height = height,
            todayIndex = report.cumulative.lastIndex.takeIf { it >= 0 },
            tooltip = { index -> ScrubTooltip("${index + 1}-е число", lines(index)) },
            pointDescription = { index -> (listOf("${index + 1}-е число") + lines(index)).joinToString(", ") },
        )
        OverviewLegend(
            listOfNotNull(
                LegendMark.Line(expense) to RuMonths.lowerNominative(report.month),
                (LegendMark.DashedLine(colors.outline) to baseName).takeIf { hasBase },
            ),
            Modifier.padding(top = 6.dp),
        )
    }
}

internal fun incomeExpenseLines(month: IncomeExpenseMonth): List<String> = listOf(
    "доходы ${month.values.income.text()}",
    "расходы ${month.values.expense.text()}",
)

/** «Ноябрь 2026, по 18-е». */
internal fun chartMonthTitle(month: IncomeExpenseMonth): String =
    "${RuMonths.nominative(month.month)} ${month.month.year}" + if (month.isPartial) ", по ${month.through.day}-е" else ""

@Composable
internal fun IncomeExpenseBars(months: List<IncomeExpenseMonth>, period: AnalyticsPeriod, height: Dp, host: WideHost) {
    val extended = MonetaTheme.extendedColors
    BarChart(
        groups = months.map { BarGroup(RuMonths.short(it.month), listOf(it.values.income.whole(), it.values.expense.whole()), it.isPartial) },
        colors = listOf(extended.chartIncome, extended.chartExpense),
        contentDescription = "Доходы и расходы по месяцам, ${RuMonths.range(months.first().month, months.last().month)}",
        selectedIndex = months.indexOfFirst { period == AnalyticsPeriod.Month(it.month) }.takeIf { it >= 0 },
        onSelect = { host.setPeriod(AnalyticsPeriod.Month(months[it].month)) },
        height = height,
        tooltip = { index -> ScrubTooltip(chartMonthTitle(months[index]), incomeExpenseLines(months[index])) },
        groupDescription = { index -> (listOf(chartMonthTitle(months[index])) + incomeExpenseLines(months[index])).joinToString(", ") },
    )
    OverviewLegend(
        listOf(LegendMark.Swatch(extended.chartIncome) to "доходы", LegendMark.Swatch(extended.chartExpense) to "расходы"),
        Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun MonthsChartCard(data: ReportData<OverviewData>, height: Dp, host: WideHost, modifier: Modifier = Modifier) {
    val totals = data.report.totals.totals
    WideCard("Доходы и расходы", modifier) {
        WideFigure(totals.savings.text(AmountSign.Explicit))
        WideNote("доходы минус расходы за период, без переводов в накопления", Modifier.padding(bottom = 8.dp), maxLines = 1)
        IncomeExpenseBars(data.report.months.months, data.period, height, host)
    }
}

/** «+8 700», «новая», «—»; whether it is worth noticing. */
internal fun changeText(delta: DeltaValue?): String = when (delta) {
    null, DeltaValue.Same -> "—"
    DeltaValue.New -> "новая"
    is DeltaValue.Change -> delta.text
}

@Composable
private fun CategoriesBlock(data: ReportData<OverviewData>, two: Boolean, rows: Int, host: WideHost) {
    val report = data.report.categories
    val present = report.rows.filter { it.amount.amountMinor > 0 }
    val shown = present.take(rows * 2)
    val against = if (report.baseAvailable) ", разница: ${comparisonBaseLabel(report.base, data.period, report.clip).lowercase()}" else ""
    WideCard(
        "Куда ушло",
        note = "${report.total.text()} за период$against",
        trailing = { WideLink("По месяцам", { host.openReport(WideReport.Categories) }) },
    ) {
        if (shown.isEmpty()) {
            WideNote("Расходов за период нет", Modifier.padding(vertical = 8.dp))
            return@WideCard
        }
        val max = shown.first().amount.amountMinor.toFloat()
        val columns = if (two) shown.chunked((shown.size + 1) / 2) else listOf(shown)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            columns.forEach { part ->
                Column(Modifier.weight(1f)) { part.forEach { CategoryLine(it, max, report.baseAvailable, data.refs, host) } }
            }
            if (two && columns.size == 1) Box(Modifier.weight(1f))
        }
        val rest = present.size - shown.size
        if (rest > 0) WideLink("и ещё ${categoriesCount(rest)}", { host.openReport(WideReport.Categories) })
    }
}

@Composable
private fun CategoryLine(row: CategoryShare, max: Float, withDelta: Boolean, refs: AnalyticsRefs, host: WideHost) {
    val colors = MonetaTheme.colors
    val item = CardItem.Category(row.categoryId)
    val avatar = refs.avatar(row.categoryId)
    val notable = row.delta?.ratio?.let { abs(it) > NOTABLE_CHANGE } == true
    Row(
        Modifier
            .fillMaxWidth()
            .height(denseHeight(34.dp))
            .clip(MtShapes.sm)
            .background(if (host.shown == item) colors.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Button) { host.show(item) }
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryAvatar(avatar.icon, avatar.color, size = 22.dp, iconSize = 14.dp)
        GridText(refs.categoryName(row.categoryId), Modifier.weight(1.5f))
        Box(Modifier.weight(1f)) { ShareStrip(row.amount.amountMinor / max) }
        Box(Modifier.width(84.dp), contentAlignment = Alignment.CenterEnd) { GridText(row.amount.number(), bold = true) }
        if (withDelta) {
            Box(Modifier.width(78.dp), contentAlignment = Alignment.CenterEnd) {
                GridText(changeText(row.delta?.toDeltaValue()), color = if (notable) colors.onSurface else colors.onSurfaceVariant)
            }
        }
    }
}
