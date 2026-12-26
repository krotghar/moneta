package app.moneta.feature.analytics.ui.wide

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.CalendarDay
import app.moneta.core.analytics.report.CalendarMonth
import app.moneta.core.analytics.report.CalendarYear
import app.moneta.core.analytics.report.HeatLevel
import app.moneta.core.analytics.report.PeriodRecords
import app.moneta.core.analytics.report.WeekdayReport
import app.moneta.core.analytics.report.calendarMonth
import app.moneta.core.analytics.report.calendarYear
import app.moneta.core.analytics.report.periodReview
import app.moneta.core.analytics.report.weekdays
import app.moneta.core.designsystem.chart.CalendarYearHeatmap
import app.moneta.core.designsystem.chart.HeatMonth
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.ui.WeekdaysBlock
import app.moneta.feature.analytics.ui.dayTitle
import app.moneta.feature.analytics.ui.number
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.toChart
import app.moneta.feature.analytics.ui.whole
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

private val weekdayNames = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")

/** [records] — of the shown month, for the same count of free days as in «Итоги». */
private class CalendarData(val month: CalendarMonth?, val records: PeriodRecords?, val year: CalendarYear?, val weekdays: WeekdayReport)

@Composable
internal fun CalendarMonthGrid(host: WideHost) {
    val viewModel = reportViewModel("wide-calendar", Unit) { book, period, _ ->
        if (period is AnalyticsPeriod.Year) {
            CalendarData(null, null, book.calendarYear(period.year), book.weekdays(period))
        } else {
            val month = AnalyticsPeriod.Month(monthOf(period, book.today))
            CalendarData(book.calendarMonth(month.month), book.periodReview(month).records, null, book.weekdays(month))
        }
    }
    WideReady(viewModel) { data ->
        val month = data.report.month
        WideScroll {
            RatePlate(data, data.book.warnings, host)
            if (month != null) {
                if (data.period !is AnalyticsPeriod.Month) WideNote("${RuMonths.nominative(month.month)} ${month.month.year}", color = MonetaTheme.colors.onSurface)
                MonthDays(month, data.today, host)
                WideNote(noSpendText(data.report.records) + "Чем насыщеннее цвет, тем дороже день.")
            }
            data.report.year?.let { year ->
                Box(Modifier.widthIn(max = MaxGridWidth)) {
                    CalendarYearHeatmap(
                        months = year.months.map { item ->
                            HeatMonth(
                                name = RuMonths.nominative(item.month),
                                levels = item.days.map { it.level.toChart() },
                                leadingBlanks = item.month.firstDay.dayOfWeek.ordinal,
                                futureFromDay = item.days.firstOrNull { it.isFuture }?.date?.day,
                            )
                        },
                        selectedMonth = null,
                        onSelectMonth = { index ->
                            val picked = year.months[index].month
                            if (picked.firstDay <= data.today) host.setPeriod(AnalyticsPeriod.Month(picked))
                        },
                    )
                }
                WideNote("Щелчок по месяцу открывает его дни.")
            }
            Box(Modifier.widthIn(max = MaxGridWidth)) { WeekdaysBlock(data.report.weekdays) }
        }
    }
}

private val MaxGridWidth = 1100.dp

/** «Дней без трат: 6 из 24. »; empty while there is nothing to count. */
internal fun noSpendText(records: PeriodRecords?): String =
    if (records == null || records.elapsedDays == 0) "" else "Дней без трат: ${records.noSpendDays} из ${records.elapsedDays}. "

/** The day [step] days from [from] within the month up to [today]; nothing chosen — the last one there is. */
internal fun stepDay(from: LocalDate?, step: Int, month: CalendarMonth, today: LocalDate): LocalDate? {
    val days = month.days.map { it.date }.filter { it <= today }
    if (from == null || from !in days) return days.lastOrNull()
    return from.plus(step, DateTimeUnit.DAY).takeIf { it in days } ?: from
}

@Composable
private fun MonthDays(month: CalendarMonth, today: LocalDate, host: WideHost) {
    val shown = (host.shown as? CardItem.Day)?.date
    val overlays = LocalWindowLayout.current.size?.cardOverlays == true
    var cursor by remember(month.month) { mutableStateOf<LocalDate?>(null) }
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun move(step: Int) {
        val next = stepDay(cursor ?: shown, step, month, today) ?: return
        cursor = next
        if (!overlays) host.show(CardItem.Day(next))
    }
    fun take(key: Key, act: Boolean): Boolean {
        when (key) {
            Key.DirectionLeft -> if (act) move(-1)
            Key.DirectionRight -> if (act) move(1)
            Key.DirectionUp -> if (act) move(-7)
            Key.DirectionDown -> if (act) move(7)
            Key.Enter, Key.NumPadEnter, Key.Spacebar -> if (act) cursor?.let { host.show(CardItem.Day(it)) }
            else -> return false
        }
        return true
    }
    MtShortcuts { shortcut ->
        val arrow = shortcut.key in ArrowKeys && !shortcut.command
        if (arrow) focus.requestFocus()
        arrow && take(shortcut.key, act = true)
    }
    Column(
        Modifier
            .widthIn(max = MaxGridWidth)
            .focusRequester(focus)
            .onFocusChanged { focused = it.hasFocus }
            .onKeyEvent { take(it.key, act = it.type == KeyEventType.KeyDown) }
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            weekdayNames.forEach { WideNote(it, Modifier.weight(1f).padding(horizontal = 9.dp)) }
        }
        val cells: List<CalendarDay?> = List(month.month.firstDay.dayOfWeek.ordinal) { null } + month.days
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                week.forEach { day ->
                    if (day == null) {
                        Box(Modifier.weight(1f))
                    } else {
                        DayCell(day, today, chosen = day.date == shown, marked = focused && day.date == cursor, Modifier.weight(1f)) {
                            cursor = day.date
                            focus.requestFocus()
                            host.show(CardItem.Day(day.date))
                        }
                    }
                }
                repeat(7 - week.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayCell(day: CalendarDay, today: LocalDate, chosen: Boolean, marked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val fill = when (day.level) {
        HeatLevel.NONE -> colors.surfaceContainerLow
        HeatLevel.L1 -> extended.chartHeat[0]
        HeatLevel.L2 -> extended.chartHeat[1]
        HeatLevel.L3 -> extended.chartHeat[2]
        HeatLevel.L4 -> extended.chartHeat[3]
        HeatLevel.MAX -> extended.chartExpense
    }
    val content = if (day.level == HeatLevel.L4 || day.level == HeatLevel.MAX) extended.onChartStrong else colors.onSurface
    val shape = RoundedCornerShape(9.dp)
    val spent = day.amount.whole() != 0L
    Column(
        modifier
            .height(72.dp)
            .clip(shape)
            .background(if (day.isFuture) Color.Transparent else fill)
            .then(
                when {
                    chosen -> Modifier.border(2.dp, colors.primary, shape)
                    marked -> Modifier.border(1.dp, colors.primary, shape)
                    day.isFuture -> Modifier.border(1.dp, colors.surfaceContainerHighest, shape)
                    else -> Modifier
                },
            )
            .focusProperties { canFocus = false }
            .then(if (day.isFuture) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .semantics {
                contentDescription = "${dayTitle(day.date, today)}: ${if (spent) day.amount.text() else "без трат"}"
                selected = chosen
            }
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        WideNote("${day.date.day}", color = if (day.isFuture) colors.onSurfaceVariant else content)
        if (!day.isFuture) GridText(if (spent) day.amount.number(AmountSign.Auto) else "—", color = content, bold = spent)
    }
}
