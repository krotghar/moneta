package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.analytics.report.IncomeExpenseMonth
import app.moneytracker.core.analytics.report.IncomeExpenseReport
import app.moneytracker.core.analytics.report.incomeExpense
import app.moneytracker.core.designsystem.chart.AxisLabel
import app.moneytracker.core.designsystem.chart.BarChart
import app.moneytracker.core.designsystem.chart.BarGroup
import app.moneytracker.core.designsystem.chart.ChartGuide
import app.moneytracker.core.designsystem.chart.LineChart
import app.moneytracker.core.designsystem.chart.LineSeries
import app.moneytracker.core.designsystem.chart.ScrubTooltip
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel
import app.moneytracker.feature.analytics.state.ReportData
import app.moneytracker.feature.analytics.state.RuMonths
import kotlin.math.roundToLong

/** Months of data behind the bars; six are visible, the rest scroll in from the left. */
private const val WINDOW_MONTHS = 24
private const val VISIBLE_MONTHS = 6

@Composable
internal fun IncomeExpenseScreen(nav: ReportNav) {
    val viewModel = reportViewModel("income-expense", Unit) { book, period, _ -> book.incomeExpense(period, WINDOW_MONTHS) }
    val state by viewModel.state.collectAsStateWithLifecycle()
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
        item(key = "chart") { MonthsBlock(data) }
        item(key = "rate") { SavingsRateBlock(data.report) }
    }
}

@Composable
private fun MonthsBlock(data: ReportData<IncomeExpenseReport>) {
    val months = data.report.months
    var selected by rememberSaveable(data.period.toString()) { mutableStateOf(months.lastIndex) }
    val extended = MoneyTrackerTheme.extendedColors
    val chartWidthMonths = months.size > VISIBLE_MONTHS
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Legend(showEarlier = chartWidthMonths)
        BarChart(
            groups = months.map { BarGroup(RuMonths.short(it.month), listOf(it.values.income.whole(), it.values.expense.whole()), it.isPartial) },
            colors = listOf(extended.chartIncome, extended.chartExpense),
            contentDescription = "Доходы и расходы по месяцам, ${RuMonths.range(months.first().month, months.last().month)}",
            selectedIndex = selected,
            onSelect = { selected = it },
            height = 186.dp,
            groupWidth = if (chartWidthMonths) 53.dp else null,
        )
        months.getOrNull(selected)?.let { MonthCard(it) }
    }
}

@Composable
private fun Legend(showEarlier: Boolean) {
    val colors = MoneyTrackerTheme.colors
    val extended = MoneyTrackerTheme.extendedColors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendItem("доходы", extended.chartIncome)
            LegendItem("расходы", extended.chartExpense)
        }
        if (showEarlier) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                MtIcon("swipe_right", size = 16.dp, tint = colors.onSurfaceVariant)
                Text("раньше", style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LegendItem(text: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
        Text(text, style = MoneyTrackerTheme.typography.bodySmall, color = MoneyTrackerTheme.colors.onSurfaceVariant)
    }
}

@Composable
private fun MonthCard(month: IncomeExpenseMonth) {
    val colors = MoneyTrackerTheme.colors
    val values = month.values
    val title = if (month.isPartial) {
        "${RuMonths.nominative(month.month)}, ${throughDayText(month.through)} — месяц ещё идёт"
    } else {
        "${RuMonths.nominative(month.month)} ${month.month.year}"
    }
    MoneyCard {
        Text(title, style = MoneyTrackerTheme.typography.titleSmall, color = colors.onSurface)
        val incomeColor = if (values.income.amountMinor > 0) MoneyTrackerTheme.extendedColors.amountIncome else colors.onSurface
        MoneyLine("Доходы", values.income.text(AmountSign.Explicit), amountColor = incomeColor)
        MoneyLine("Расходы", values.expense.text(AmountSign.Minus))
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
        val rate = values.savingsRate?.let { " · ${savingsRateText(it)}" }.orEmpty()
        MoneyLine("Сбережения$rate", values.savings.text(AmountSign.Explicit), bold = true)
        savingsTransfersLine(values.savingsTransfers)?.let { (label, amount) -> MoneyLine(label, amount, small = true) }
    }
}

@Composable
private fun SavingsRateBlock(report: IncomeExpenseReport) {
    val months = report.months
    val rates = months.map { month -> month.values.savingsRate?.let { (it * 100).roundToLong() } }
    if (rates.all { it == null }) return
    val colors = MoneyTrackerTheme.colors
    val average = report.averageSavingsRate?.let { (it * 100).roundToLong() }
    val known = rates.filterNotNull() + listOfNotNull(average)
    val low = known.min()
    val high = known.max()
    val range = roundChartRange(low, high, listOf(5L, 10L, 20L, 50L, 100L))
    Column(Modifier.padding(top = Spacing.space1), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChartTitle("Норма сбережений", "(доход − расход) / доход")
        LineChart(
            series = listOf(LineSeries(rates, colors.primary)),
            contentDescription = buildString {
                append("Норма сбережений по месяцам: от $low до $high\u00A0%")
                if (average != null) append(", в среднем $average\u00A0%")
            },
            xLabels = rates.mapIndexedNotNull { index, rate -> rate?.let { AxisLabel(index, percentNumberText(it)) } },
            height = 132.dp,
            guides = listOfNotNull(average?.let { ChartGuide(it, colors.onSurfaceVariant, "в среднем ${percentNumberText(it)}", dashed = true) }),
            todayIndex = rates.lastIndex.takeIf { rates.last() != null },
            pointSpacing = if (months.size > VISIBLE_MONTHS) 53.dp else null,
            yMin = range.first,
            yMax = range.last,
            yLabel = ::percentNumberText,
            tooltip = { index -> RateTooltip(months[index]) },
        )
    }
}

@Composable
private fun RateTooltip(month: IncomeExpenseMonth) {
    val values = month.values
    val title = if (month.isPartial) {
        "${RuMonths.nominative(month.month)}, ${throughDayText(month.through)}"
    } else {
        "${RuMonths.nominative(month.month)} ${month.month.year}"
    }
    ScrubTooltip(
        title = title,
        lines = listOfNotNull(
            values.savingsRate?.let { "норма ${savingsRateText(it)}" },
            "сбережения ${values.savings.text(AmountSign.Explicit)}",
        ),
    )
}
