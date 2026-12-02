package app.moneytracker.core.designsystem.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs

/** Spending step of a day: `chart-heat-1…4`, MAX — `chart-expense`, NONE — no spending. */
enum class HeatLevel { NONE, L1, L2, L3, L4, MAX }

/** Day [day] of the month; [amountLabel] — «254к», null for a day without spending; future days are outlined. */
@Immutable
data class HeatDay(val day: Int, val level: HeatLevel, val amountLabel: String?, val isFuture: Boolean = false)

@Composable
private fun HeatLevel.fill(): Color {
    val extended = MoneyTrackerTheme.extendedColors
    return when (this) {
        HeatLevel.NONE -> Color.Transparent
        HeatLevel.L1 -> extended.chartHeat[0]
        HeatLevel.L2 -> extended.chartHeat[1]
        HeatLevel.L3 -> extended.chartHeat[2]
        HeatLevel.L4 -> extended.chartHeat[3]
        HeatLevel.MAX -> extended.chartExpense
    }
}

@Composable
private fun HeatLevel.content(): Color =
    if (this == HeatLevel.L4 || this == HeatLevel.MAX) MoneyTrackerTheme.extendedColors.onChartStrong else MoneyTrackerTheme.colors.onSurface

private val WEEKDAYS = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")
private val WEEKDAYS_SHORT = listOf("П", "В", "С", "Ч", "П", "С", "В")

/**
 * Month grid Mon–Sun with weekday header «пн…вс». [leadingBlanks] — cells before day 1 (0 = Monday). Cell 46 dp:
 * number and amount, fill by level (text `on-surface` on 1–3, `onChartStrong` on 4 and MAX), future — outline,
 * [selectedDay] — 2 dp `on-surface` ring. [compact] — summary mini grid: 20 dp cells without text, header
 * «П В С Ч П С В».
 */
@Composable
fun CalendarMonthHeatmap(
    days: List<HeatDay>,
    leadingBlanks: Int,
    modifier: Modifier = Modifier,
    selectedDay: Int? = null,
    onSelectDay: ((Int) -> Unit)? = null,
    compact: Boolean = false,
) {
    val colors = MoneyTrackerTheme.colors
    val gap = if (compact) 3.dp else Spacing.space1
    val cells: List<HeatDay?> = List(leadingBlanks) { null } + days
    Column(
        modifier.then(if (compact) Modifier.clearAndSetSemantics { } else Modifier),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            (if (compact) WEEKDAYS_SHORT else WEEKDAYS).forEach { label ->
                Text(
                    label,
                    style = MoneyTrackerTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = if (compact) Modifier.width(20.dp) else Modifier.weight(1f),
                )
            }
        }
        cells.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                week.forEach { day ->
                    val cellModifier = if (compact) Modifier.size(20.dp) else Modifier.weight(1f).height(46.dp)
                    when {
                        day == null -> Spacer(cellModifier)
                        compact -> MiniCell(day.level, day.isFuture, 20.dp, MtShapes.xs, cellModifier)
                        else -> DayCell(day, day.day == selectedDay, onSelectDay, cellModifier)
                    }
                }
                repeat(7 - week.size) { Spacer(if (compact) Modifier.size(20.dp) else Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayCell(day: HeatDay, selected: Boolean, onSelectDay: ((Int) -> Unit)?, modifier: Modifier) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    val content = if (day.level == HeatLevel.NONE) colors.onSurfaceVariant else day.level.content()
    Column(
        modifier
            .clip(MtShapes.sm)
            .background(if (day.isFuture) Color.Transparent else day.level.fill())
            .then(
                when {
                    selected -> Modifier.border(2.dp, colors.onSurface, MtShapes.sm)
                    day.isFuture -> Modifier.border(1.dp, colors.outlineVariant, MtShapes.sm)
                    else -> Modifier
                },
            )
            .then(
                if (onSelectDay != null && !day.isFuture) {
                    Modifier.clickable(role = Role.Button) { onSelectDay(day.day) }
                } else {
                    Modifier
                },
            )
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(day.day.toString(), day.amountLabel).joinToString(", ")
                this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            day.day.toString(),
            style = typography.labelMedium.copy(fontWeight = if (day.level == HeatLevel.NONE) FontWeight.Medium else FontWeight.SemiBold),
            color = if (day.isFuture) colors.onSurfaceVariant else content,
            maxLines = 1,
        )
        if (day.amountLabel != null && !day.isFuture) {
            Text(
                withCurrencyGlyphs(day.amountLabel),
                style = typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = content,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.alpha(0.85f),
            )
        }
    }
}

@Composable
private fun MiniCell(level: HeatLevel, future: Boolean, size: Dp, shape: RoundedCornerShape, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(if (future) Color.Transparent else level.fill())
            .then(if (future) Modifier.border(1.dp, MoneyTrackerTheme.colors.outlineVariant, shape) else Modifier),
    )
}

/** One mini month of the year view: [levels] per day, [leadingBlanks] as in [CalendarMonthHeatmap]. */
@Immutable
data class HeatMonth(val name: String, val levels: List<HeatLevel>, val leadingBlanks: Int, val futureFromDay: Int? = null)

private val YearCellShape = RoundedCornerShape(2.dp)

/**
 * Year: 12 mini months (9 dp cells, gap 2) in 4 columns, the [selectedMonth] name bold; tap on a month calls
 * [onSelectMonth] with its index 0..11.
 */
@Composable
fun CalendarYearHeatmap(
    months: List<HeatMonth>,
    modifier: Modifier = Modifier,
    selectedMonth: Int? = null,
    onSelectMonth: ((Int) -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.space3)) {
        months.withIndex().chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                row.forEach { (index, month) ->
                    val selected = index == selectedMonth
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(MtShapes.xs)
                            .then(if (onSelectMonth != null) Modifier.clickable(role = Role.Button) { onSelectMonth(index) } else Modifier)
                            .clearAndSetSemantics {
                                contentDescription = month.name
                                this.selected = selected
                            },
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            month.name,
                            style = MoneyTrackerTheme.typography.labelSmall.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                        val cells: List<HeatLevel?> = List(month.leadingBlanks) { null } + month.levels
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            cells.withIndex().chunked(7).forEach { week ->
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    week.forEach { (cellIndex, level) ->
                                        if (level == null) {
                                            Spacer(Modifier.size(9.dp))
                                        } else {
                                            val day = cellIndex - month.leadingBlanks + 1
                                            val future = month.futureFromDay != null && day >= month.futureFromDay
                                            MiniCell(level, future, 9.dp, YearCellShape)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Legend «меньше ▢▢▢▢▢ больше» (steps 1–4 and the maximum) with an optional [note] on the right («в тысячах ֏»). */
@Composable
fun HeatScale(modifier: Modifier = Modifier, note: String? = null) {
    val colors = MoneyTrackerTheme.colors
    val style = MoneyTrackerTheme.typography.bodySmall
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("меньше", style = style, color = colors.onSurfaceVariant)
        listOf(HeatLevel.L1, HeatLevel.L2, HeatLevel.L3, HeatLevel.L4, HeatLevel.MAX).forEach { level ->
            Box(Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)).background(level.fill()))
        }
        Text("больше", style = style, color = colors.onSurfaceVariant)
        if (note != null) {
            Spacer(Modifier.weight(1f))
            Text(withCurrencyGlyphs(note), style = style, color = colors.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Day-of-week bar: «Пн», value in whole units, its formatted text; [isMax] — the highlighted (saturated) bar. */
@Immutable
data class WeekdayBar(val label: String, val value: Long, val amountText: String, val isMax: Boolean)

private val WeekdayBarShape = RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)

/** Horizontal bars by day of week, width relative to the maximum; the others at 0.55. */
@Composable
fun WeekdayBars(bars: List<WeekdayBar>, modifier: Modifier = Modifier) {
    val colors = MoneyTrackerTheme.colors
    val style = MoneyTrackerTheme.typography.bodySmall
    val max = bars.maxOfOrNull { it.value }?.takeIf { it > 0 } ?: 1L
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        bars.forEach { bar ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                Text(bar.label, style = style, color = colors.onSurfaceVariant, modifier = Modifier.width(24.dp), maxLines = 1)
                Box(Modifier.weight(1f).height(8.dp).clip(WeekdayBarShape).background(colors.surfaceContainerHighest)) {
                    Box(
                        Modifier
                            .fillMaxWidth((bar.value.toFloat() / max).coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(WeekdayBarShape)
                            .alpha(if (bar.isMax) 1f else 0.55f)
                            .background(MoneyTrackerTheme.extendedColors.chartExpense),
                    )
                }
                Text(
                    withCurrencyGlyphs(bar.amountText),
                    style = style.copy(fontFeatureSettings = "tnum", fontWeight = if (bar.isMax) FontWeight.SemiBold else FontWeight.Normal),
                    color = colors.onSurface,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.width(64.dp),
                )
            }
        }
    }
}
