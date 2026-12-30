package app.moneta.feature.analytics.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.analytics.AnalyticsFlowFilter
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowSelection
import app.moneta.core.analytics.flows
import app.moneta.core.analytics.report.CalendarDay
import app.moneta.core.analytics.report.CalendarMonth
import app.moneta.core.analytics.report.CalendarYear
import app.moneta.core.analytics.report.HeatLevel
import app.moneta.core.analytics.report.WeekdayReport
import app.moneta.core.analytics.report.calendarMonth
import app.moneta.core.analytics.report.calendarYear
import app.moneta.core.analytics.report.weekdays
import app.moneta.core.designsystem.chart.compactAmountLabel
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.IosBar
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.ui.dayText
import app.moneta.feature.analytics.ui.defaultDay
import app.moneta.feature.analytics.ui.signedFlowsText
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.whole
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import org.koin.core.Koin

private const val WEEK = 7
private const val LARGEST_DAY = 22f

/** [year] — instead of the days of [month] when the period is a year. */
internal class CalendarData(val month: CalendarMonth, val day: LocalDate?, val operations: FlowSelection?, val weekdays: WeekdayReport, val year: CalendarYear?)

/** [params] — the day that was touched. */
internal fun calendarPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage<LocalDate?, CalendarData>(
    koin, null, navigator,
    { book, period, picked ->
        val month = book.calendarMonth(period.lastMonth)
        val shown = AnalyticsPeriod.Month(period.lastMonth)
        val year = period as? AnalyticsPeriod.Year
        val day = picked?.takeIf { it.yearMonth == month.month } ?: defaultDay(month, book.today)
        CalendarData(month, day, day?.let { book.flows(AnalyticsFlowFilter(shown, date = it)) }, book.weekdays(year ?: shown), year?.let { book.calendarYear(it.year) })
    },
    onPeriod = { picked, period -> picked?.takeIf { it.isIn(period) } },
) { data, _, page ->
    val report = data.report
    val year = report.year
    if (year != null) {
        gap("year-gap", 8f)
        yearRows(year, data) { page.setPeriod(AnalyticsPeriod.Month(it)) }
        weekdays(report.weekdays)
        return@ReportPage
    }
    +ReportItem.Card("month", 330f) { MonthGrid(report.month, report.day) { day -> page.choose { day } } }
    val day = report.day
    val operations = report.operations
    if (day != null && operations != null) {
        header("day", RuDates.dayMonth(day), if (operations.count > 0) signedFlowsText(operations.flows, data.book.mainCurrency) else null)
        if (operations.count == 0) +ReportItem.Note("no-operations", "Трат нет")
        operationRows(operations.flows, data.refs, data.book.mainCurrency, navigator) { data.refs.categoryName(it.categoryId) }
    }
    weekdays(report.weekdays)
}

private fun ReportLines.weekdays(report: WeekdayReport) {
    header("weekdays", "По дням недели", "в среднем, без регулярных")
    +ReportItem.Card("weekdays-card", 250f) { Weekdays(report) }
}

/** The begun months of a year; a touch opens the days of one. */
private fun ReportLines.yearRows(year: CalendarYear, data: ReportData<*>, onOpen: (YearMonth) -> Unit) {
    val months = year.months.filter { it.month.firstDay <= data.today }.map { it.month to it.days.sumOf { day -> day.amount.amountMinor } }
    val most = months.maxOfOrNull { it.second }?.coerceAtLeast(1)?.toFloat() ?: 1f
    rows(
        months.map { (month, spent) ->
            RowUi(
                key = "month-$month",
                title = RuDates.monthName(month, month.year),
                amount = Money(spent, data.book.mainCurrency).text(),
                fraction = (spent / most).coerceIn(0f, 1f),
                chevron = true,
                onClick = { onOpen(month) },
            )
        },
    )
}

/** The operations of one day. */
internal fun dayPage(koin: Koin, date: String, navigator: IosAnalyticsNavigator): IosReportScreen {
    val day = LocalDate.parse(date)
    return ReportPage(
        koin, Unit, navigator, { book, _, _ -> book.flows(AnalyticsFlowFilter(AnalyticsPeriod.Custom(day, day))) }, periods = false,
        title = { dayText(day, it.today) },
    ) { data, _, _ ->
        operations(data.report, data, navigator) { data.refs.categoryName(it.categoryId) }
    }
}

/** How much of the colour of the spending a day has. */
private fun HeatLevel.strength(): Float = when (this) {
    HeatLevel.NONE -> 0f
    HeatLevel.L1 -> 0.14f
    HeatLevel.L2 -> 0.32f
    HeatLevel.L3 -> 0.54f
    HeatLevel.L4, HeatLevel.MAX -> 0.92f
}

@Composable
private fun MonthGrid(month: CalendarMonth, selected: LocalDate?, onSelect: (LocalDate) -> Unit) {
    val colors = IosTheme.colors
    val cells: List<CalendarDay?> = List(month.month.firstDay.dayOfWeek.ordinal) { null } + month.days
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            RuDates.weekdaysShort.forEach { FittedText(it, labelStyle().copy(textAlign = TextAlign.Center), colors.secondary, Modifier.weight(1f).clearAndSetSemantics {}) }
        }
        cells.chunked(WEEK).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                week.forEach { day -> Box(Modifier.weight(1f)) { if (day != null) DayCell(day, day.date == selected, onSelect) } }
                repeat(WEEK - week.size) { Box(Modifier.weight(1f)) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            IosText("меньше", labelStyle(), colors.secondary)
            listOf(HeatLevel.L1, HeatLevel.L2, HeatLevel.L3, HeatLevel.L4).forEach {
                Box(Modifier.size(16.dp, 10.dp).background(ChartColors.expense.copy(alpha = it.strength()), RoundedCornerShape(3.dp)))
            }
            IosText("больше", labelStyle(), colors.secondary)
        }
    }
}

@Composable
private fun DayCell(day: CalendarDay, picked: Boolean, onSelect: (LocalDate) -> Unit) {
    val colors = IosTheme.colors
    val type = IosTheme.type
    val shape = RoundedCornerShape(9.dp)
    val strong = day.level == HeatLevel.L4 || day.level == HeatLevel.MAX
    val ink = when {
        day.isFuture -> colors.tertiary
        strong -> if (colors.dark) Color.Black else Color.White
        else -> colors.label
    }
    val spent = day.amount.amountMinor > 0
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ChartColors.expense.copy(alpha = day.level.strength()))
            .then(if (picked) Modifier.border(2.5.dp, colors.tint, shape) else Modifier)
            .then(if (day.isFuture) Modifier else Modifier.clickable(interactionSource = null, indication = null) { onSelect(day.date) })
            .heightIn(min = 44.dp)
            .padding(horizontal = 2.dp, vertical = 4.dp)
            .clearAndSetSemantics {
                contentDescription = "${RuDates.dayMonth(day.date)}, ${if (spent) spokenAmount(day.amount.text()) else "без трат"}"
                selected = picked
                if (!day.isFuture) {
                    role = Role.Button
                    onClick { onSelect(day.date); true }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // One size for all the days: two digits of a larger one would not fit the cell.
        val size = minOf(type.subheadline.fontSize.value, LARGEST_DAY)
        FittedText("${day.date.day}", type.subheadline.tabular().copy(fontSize = size.sp, lineHeight = (size * 1.3f).sp, textAlign = TextAlign.Center), ink)
        // The least size a sum is still read at; it is in the row of the day too.
        if (spent && !type.huge) FittedText(compactAmountLabel(day.amount.whole()), type.caption.tabular().copy(fontSize = 10.sp, lineHeight = 12.sp), ink)
    }
}

@Composable
private fun Weekdays(report: WeekdayReport) {
    val type = IosTheme.type
    val most = report.days.maxOf { it.average.amountMinor }.coerceAtLeast(1).toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        report.days.forEach { day ->
            val amount = nearAmount(day.average)
            Row(
                Modifier.clearAndSetSemantics { contentDescription = "${RuDates.weekdayShort(day.dayOfWeek)}, ${spokenAmount(amount)}" },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FittedText(RuDates.weekdayShort(day.dayOfWeek), type.subheadline, IosTheme.colors.label, Modifier.widthIn(min = if (type.large) 40.dp else 24.dp))
                IosBar((day.average.amountMinor / most).coerceAtLeast(0f), Modifier.weight(1f))
                FittedText(amount, type.subheadline.tabular().copy(textAlign = TextAlign.End), IosTheme.colors.label, Modifier.widthIn(min = if (type.large) 130.dp else 88.dp))
            }
        }
    }
}
