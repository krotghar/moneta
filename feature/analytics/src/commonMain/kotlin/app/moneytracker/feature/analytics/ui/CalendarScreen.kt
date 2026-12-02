package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsFlowFilter
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.FlowSelection
import app.moneytracker.core.analytics.FlowType
import app.moneytracker.core.analytics.flows
import app.moneytracker.core.analytics.report.CalendarMonth
import app.moneytracker.core.analytics.report.CalendarYear
import app.moneytracker.core.analytics.report.WeekdayReport
import app.moneytracker.core.analytics.report.calendarMonth
import app.moneytracker.core.analytics.report.calendarYear
import app.moneytracker.core.analytics.report.weekdays
import app.moneytracker.core.designsystem.chart.CalendarMonthHeatmap
import app.moneytracker.core.designsystem.chart.CalendarYearHeatmap
import app.moneytracker.core.designsystem.chart.HeatDay
import app.moneytracker.core.designsystem.chart.HeatLevel
import app.moneytracker.core.designsystem.chart.HeatMonth
import app.moneytracker.core.designsystem.chart.HeatScale
import app.moneytracker.core.designsystem.chart.WeekdayBar
import app.moneytracker.core.designsystem.chart.WeekdayBars
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.navigation.AnalyticsOpsRoute
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel
import app.moneytracker.feature.analytics.state.AnalyticsRefs
import app.moneytracker.feature.analytics.state.ReportData
import app.moneytracker.feature.analytics.state.RuMonths
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import app.moneytracker.core.analytics.report.HeatLevel as DomainHeatLevel

/** What the calendar shows: a month with its chosen day, or a year; and the weekdays of the shown period. */
internal sealed interface CalendarView {
    val weekdays: WeekdayReport

    class Month(val month: CalendarMonth, val selected: LocalDate?, val day: FlowSelection?, override val weekdays: WeekdayReport) : CalendarView

    class Year(val year: CalendarYear, override val weekdays: WeekdayReport) : CalendarView
}

@Composable
internal fun CalendarScreen(nav: ReportNav) {
    val viewModel = reportViewModel<LocalDate?, CalendarView>("calendar", null) { book, period, selected ->
        calendarView(book, period, selected)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReportScaffold(
        title = "Календарь расходов",
        state = state,
        onBack = nav.back,
        onPeriodChange = { period ->
            viewModel.updateParams { null }
            viewModel.setPeriod(period)
        },
        verticalSpacing = 8.dp,
    ) { data ->
        if (data.book.isEmpty) {
            item(key = "empty") {
                CenteredNote("calendar_month", "Расходов пока нет", "Календарь покажет, в какие дни уходит больше денег.")
            }
            return@ReportScaffold
        }
        when (val view = data.report) {
            is CalendarView.Month -> {
                item(key = "month") {
                    MonthView(view, data, onSelect = { day -> viewModel.updateParams { day } }) { day ->
                        nav.open(AnalyticsOpsRoute(date = day.toString()))
                    }
                }
            }
            is CalendarView.Year -> {
                item(key = "year") {
                    YearView(view, data.today) { month -> viewModel.setPeriod(AnalyticsPeriod.Month(month)) }
                }
            }
        }
        item(key = "weekdays") { WeekdaysBlock(data.report.weekdays) }
    }
}

/** A year period is shown as a year; any other — the month view of its last month. */
private fun calendarView(book: AnalyticsBook, period: AnalyticsPeriod, selected: LocalDate?): CalendarView {
    if (period is AnalyticsPeriod.Year) return CalendarView.Year(book.calendarYear(period.year), book.weekdays(period))
    val month = period.lastMonth
    val calendar = book.calendarMonth(month)
    val day = selected?.takeIf { it.yearMonth == month } ?: defaultDay(calendar, book.today)
    val selection = day?.let { book.flows(AnalyticsFlowFilter(AnalyticsPeriod.Month(month), date = it)) }
    return CalendarView.Month(calendar, day, selection, book.weekdays(AnalyticsPeriod.Month(month)))
}

/** Today in the current month, otherwise the biggest day; nothing in a month without spending. */
internal fun defaultDay(month: CalendarMonth, today: LocalDate): LocalDate? = when {
    today.yearMonth == month.month -> today
    else -> month.days.firstOrNull { it.level == DomainHeatLevel.MAX }?.date
}

private fun DomainHeatLevel.toChart(): HeatLevel = HeatLevel.valueOf(name)

private fun YearMonth.leadingBlanks(): Int = firstDay.dayOfWeek.ordinal

@Composable
private fun MonthView(
    view: CalendarView.Month,
    data: ReportData<CalendarView>,
    onSelect: (LocalDate) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
) {
    val month = view.month
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalendarMonthHeatmap(
            days = month.days.map { day ->
                HeatDay(day.date.day, day.level.toChart(), heatDayLabel(day.amount.whole()), day.isFuture)
            },
            leadingBlanks = month.month.leadingBlanks(),
            selectedDay = view.selected?.day,
            onSelectDay = { number ->
                val date = LocalDate(month.month.year, month.month.month, number)
                if (date <= data.today) onSelect(date)
            },
        )
        HeatScale(note = "в тысячах ${currencySign(data)}")
        val selected = view.selected
        val day = view.day
        if (selected != null && day != null) DayCard(selected, day, data.refs, data.today) { onOpenDay(selected) }
    }
}

private fun currencySign(data: ReportData<*>): String =
    Money(0, data.book.mainCurrency).text().substringAfterLast('\u00A0')

@Composable
private fun DayCard(date: LocalDate, selection: FlowSelection, refs: AnalyticsRefs, today: LocalDate, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    val expenses = selection.flows.filter { it.type == FlowType.EXPENSE }
    val categories = expenses
        .groupBy { it.topCategoryId }
        .entries
        .sortedByDescending { entry -> entry.value.sumOf { it.amount.amountMinor } }
        .map { refs.categoryName(it.key) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MtShapes.md)
            .background(colors.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                dayTitle(date, today),
                style = MoneyTrackerTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.onSurface,
                maxLines = 1,
            )
            Text(
                if (selection.count == 0) "Расходов нет" else dayCardSubtitle(expenses.size, categories),
                style = MoneyTrackerTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 2,
            )
        }
        NumberText(
            selection.total.text(if (selection.total.amountMinor > 0) AmountSign.Minus else AmountSign.Auto),
            style = MoneyTrackerTheme.amountTypography.small.copy(fontSize = 15.sp),
        )
        MtIcon("chevron_right", tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun YearView(view: CalendarView.Year, today: LocalDate, onOpenMonth: (YearMonth) -> Unit) {
    val months = view.year.months
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalendarYearHeatmap(
            months = months.map { month ->
                HeatMonth(
                    name = RuMonths.nominative(month.month),
                    levels = month.days.map { it.level.toChart() },
                    leadingBlanks = month.month.leadingBlanks(),
                    futureFromDay = month.days.firstOrNull { it.isFuture }?.date?.day,
                )
            },
            selectedMonth = if (today.year == view.year.year) today.month.ordinal else null,
            onSelectMonth = { index ->
                val month = months[index].month
                if (month.firstDay <= today) onOpenMonth(month)
            },
        )
        Text(
            "Тап по месяцу — его календарь. Чем насыщеннее цвет, тем больше потратили за день.",
            style = MoneyTrackerTheme.typography.bodySmall,
            color = MoneyTrackerTheme.colors.onSurfaceVariant,
        )
    }
}

private val weekdayShort = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")

@Composable
private fun WeekdaysBlock(report: WeekdayReport) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GroupTitle("По дням недели", note = "в среднем за день, без регулярных")
        WeekdayBars(
            report.days.map { day ->
                WeekdayBar(weekdayShort[day.dayOfWeek.ordinal], day.average.whole(), day.average.text(), day.isMax)
            },
        )
    }
}
