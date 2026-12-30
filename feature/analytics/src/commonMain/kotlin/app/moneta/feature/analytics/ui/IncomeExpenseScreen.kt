package app.moneta.feature.analytics.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.report.IncomeExpenseMonth
import app.moneta.core.analytics.report.IncomeExpenseReport
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.designsystem.chart.AxisLabel
import app.moneta.core.designsystem.chart.BarChart
import app.moneta.core.designsystem.chart.BarGroup
import app.moneta.core.designsystem.chart.ChartGuide
import app.moneta.core.designsystem.chart.LineChart
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.chart.ScrubTooltip
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.ReportData
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

/** Months of data behind the bars; six are visible (as many as fit on a wide window), the rest scroll in from the left. */
private const val WINDOW_MONTHS = 24
private const val VISIBLE_MONTHS = 6
private val MONTH_WIDTH = 53.dp

@Composable
internal fun IncomeExpenseScreen(nav: ReportNav) {
    val viewModel = reportViewModel("income-expense", Unit) { book, period, _ -> book.incomeExpense(period, WINDOW_MONTHS) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val barsScroll = rememberScrollState(Int.MAX_VALUE)
    val rateScroll = rememberScrollState(Int.MAX_VALUE)
    ScrollTogether(barsScroll, rateScroll)
    ReportScaffold(
        title = "Доходы и расходы",
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        verticalSpacing = 8.dp,
    ) { data ->
        if (data.book.isEmpty) {
            item { NoOperationsNote(nav) }
            return@ReportScaffold
        }
        if (data.book.warnings.isNotEmpty()) item { MissingRatePlate(data.book.warnings.size) }
        item(key = "chart") { MonthsBlock(data, barsScroll) }
        item(key = "rate") { SavingsRateBlock(data.report, rateScroll) }
    }
}

/**
 * The bars and the savings rate under them show the same months: a scroll of one moves the other by the same distance
 * from the end (their widths and Y labels differ, the ends match).
 */
@Composable
private fun ScrollTogether(first: ScrollState, second: ScrollState) {
    LaunchedEffect(first, second) {
        launch { follow(first, second) }
        follow(second, first)
    }
}

private suspend fun follow(leader: ScrollState, follower: ScrollState) {
    var followerMeasured = false
    snapshotFlow { Triple(leader.maxValue - leader.value, leader.maxValue, follower.maxValue) }.collect { (fromEnd, leaderMax, followerMax) ->
        if (leaderMax == Int.MAX_VALUE || followerMax == Int.MAX_VALUE || follower.isScrollInProgress) return@collect
        val justMeasured = !followerMeasured
        followerMeasured = true
        if (justMeasured || leader.isScrollInProgress) follower.scrollTo(followerMax - fromEnd)
    }
}

@Composable
private fun MonthsBlock(data: ReportData<IncomeExpenseReport>, scrollState: ScrollState) {
    val months = data.report.months
    var selected by rememberSaveable(data.period.toString()) { mutableStateOf(months.lastIndex) }
    val extended = MonetaTheme.extendedColors
    WithVisibleMonths { visible ->
        val chartWidthMonths = months.size > visible
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OverviewLegend(
                listOf(LegendMark.Swatch(extended.chartIncome) to "доходы", LegendMark.Swatch(extended.chartExpense) to "расходы"),
                trailing = if (chartWidthMonths) "раньше" else null,
                trailingIcon = "swipe_right",
            )
            BarChart(
                groups = months.map { BarGroup(RuDates.monthShort(it.month), listOf(it.values.income.whole(), it.values.expense.whole()), it.isPartial) },
                colors = listOf(extended.chartIncome, extended.chartExpense),
                contentDescription = "Доходы и расходы по месяцам, ${RuDates.range(months.first().month, months.last().month)}",
                selectedIndex = selected,
                onSelect = { selected = it },
                height = 186.dp,
                groupWidth = if (chartWidthMonths) MONTH_WIDTH else null,
                scrollState = scrollState,
                groupDescription = { index ->
                    val values = months[index].values
                    "${monthTitle(months[index])}: доходы ${values.income.text(AmountSign.Explicit)}, " +
                        "расходы ${values.expense.text(AmountSign.Minus)}"
                },
            )
            months.getOrNull(selected)?.let { MonthCard(it) }
        }
    }
}

@Composable
private fun MonthCard(month: IncomeExpenseMonth) {
    val colors = MonetaTheme.colors
    val values = month.values
    val title = if (month.isPartial) "${monthTitle(month)} — месяц ещё идёт" else monthTitle(month)
    MoneyCard {
        Text(title, style = MonetaTheme.typography.titleSmall, color = colors.onSurface)
        val incomeColor = if (values.income.amountMinor > 0) MonetaTheme.extendedColors.amountIncome else colors.onSurface
        MoneyLine("Доходы", values.income.text(AmountSign.Explicit), amountColor = incomeColor)
        MoneyLine("Расходы", values.expense.text(AmountSign.Minus))
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
        val rate = values.savingsRate?.let { " · ${savingsRateText(it)}" }.orEmpty()
        MoneyLine("Сбережения$rate", values.savings.text(AmountSign.Explicit), bold = true)
        savingsTransfersLine(values.savingsTransfers)?.let { (label, amount) -> MoneyLine(label, amount, small = true) }
    }
}

@Composable
private fun SavingsRateBlock(report: IncomeExpenseReport, scrollState: ScrollState) {
    val months = report.months
    val rates = months.map { month -> month.values.savingsRate?.let { (it * 100).roundToLong() } }
    if (rates.all { it == null }) return
    val colors = MonetaTheme.colors
    val average = report.averageSavingsRate?.let { (it * 100).roundToLong() }
    val known = rates.filterNotNull() + listOfNotNull(average)
    val low = known.min()
    val high = known.max()
    val range = roundChartRange(low, high, listOf(5L, 10L, 20L, 50L, 100L))
    WithVisibleMonths { visible ->
        Column(Modifier.padding(top = Spacing.space1), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ChartTitle("Норма сбережений", "(доход − расход) / доход")
            LineChart(
                series = listOf(LineSeries(rates, colors.primary)),
                contentDescription = buildString {
                    append("Норма сбережений по месяцам: от $low до $high\u00A0%")
                    if (average != null) append(", в среднем ≈\u00A0$average\u00A0%")
                },
                xLabels = months.mapIndexed { index, month -> AxisLabel(index, RuDates.monthShort(month.month)) },
                height = 132.dp,
                guides = listOfNotNull(average?.let { ChartGuide(it, colors.onSurfaceVariant, "в среднем ${percentNumberText(it)}", dashed = true) }),
                todayIndex = rates.lastIndex.takeIf { rates.last() != null },
                pointSpacing = if (months.size > visible) MONTH_WIDTH else null,
                yMin = range.first,
                yMax = range.last,
                yLabel = ::percentNumberText,
                tooltip = { index -> RateTooltip(months[index]) },
                scrollState = scrollState,
                pointDescription = { index ->
                    val values = months[index].values
                    listOfNotNull(
                        monthTitle(months[index]),
                        values.savingsRate?.let { "норма ${savingsRateText(it)}" },
                        "сбережения ${values.savings.text(AmountSign.Explicit)}",
                    ).joinToString(", ")
                },
            )
        }
    }
}

@Composable
private fun RateTooltip(month: IncomeExpenseMonth) {
    val values = month.values
    ScrubTooltip(
        title = monthTitle(month),
        lines = listOfNotNull(
            values.savingsRate?.let { "норма ${savingsRateText(it)}" },
            "сбережения ${values.savings.text(AmountSign.Explicit)}",
        ),
    )
}

/** The months [content] shows without scrolling: six on a phone, as many as fit at [MONTH_WIDTH] on a wide window. */
@Composable
private fun WithVisibleMonths(content: @Composable (visible: Int) -> Unit) {
    val wide = isWideLayout()
    BoxWithConstraints {
        content(if (wide) maxOf(VISIBLE_MONTHS, (maxWidth / MONTH_WIDTH).toInt()) else VISIBLE_MONTHS)
    }
}

/** «Ноябрь 2026», or «Ноябрь, по 18-е» for the month still going. */
private fun monthTitle(month: IncomeExpenseMonth): String = if (month.isPartial) {
    "${RuDates.monthName(month.month, month.month.year)}, ${throughDayText(month.through)}"
} else {
    "${RuDates.title(month.month)}"
}
