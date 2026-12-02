package app.moneytracker.core.designsystem.showcase

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.chart.AxisLabel
import app.moneytracker.core.designsystem.chart.BarChart
import app.moneytracker.core.designsystem.chart.BarGroup
import app.moneytracker.core.designsystem.chart.ChartGuide
import app.moneytracker.core.designsystem.chart.LineChart
import app.moneytracker.core.designsystem.chart.LineSeries
import app.moneytracker.core.designsystem.chart.ScrubTooltip
import app.moneytracker.core.designsystem.chart.Sparkline
import app.moneytracker.core.designsystem.chart.TrendBars
import app.moneytracker.core.designsystem.chart.TrendLine
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs

private val novDaily = listOf(4300L, 6100, 15800, 3900, 9200, 2600, 7400, 5100, 3300, 254100, 4800, 6900, 3100, 8800, 5600, 4200, 9600, 13400)
private val octDaily = listOf(
    3800L, 5200, 14900, 4100, 9200, 3600, 6100, 4400, 2900, 253200, 5300, 4700, 2800, 6600, 4900, 3700, 2400, 3900, 8200,
    11400, 6900, 14300, 9800, 7100, 23500, 10600, 8700, 12900, 9400, 13200, 11300,
)
private val novCafe = listOf(0L, 2100, 0, 1800, 3400, 0, 4200, 0, 1500, 2300, 0, 1900, 0, 3100, 2600, 0, 2400, 3600)
private val octCafe = listOf(
    1200L, 0, 2400, 0, 1900, 2800, 0, 1500, 0, 2200, 0, 1700, 2500, 0, 1900, 0, 2100, 0, 1800, 0, 2600, 1400, 0, 2300, 0,
    1900, 0, 1700, 0, 0, 1900,
)
private val capital = listOf(
    2_410_000L, 2_450_000, 2_520_000, 2_490_000, 2_580_000, 2_630_000, 2_700_000, 2_660_000, 2_780_000, 2_840_000,
    2_880_710, 3_020_710,
)
private val capitalMonths = listOf("дек", "янв", "фев", "мар", "апр", "май", "июн", "июл", "авг", "сен", "окт", "ноя")
private val cafeByMonth = listOf(16900L, 18800, 17100, 16500, 17900, 18200, 21500, 23900, 27100, 29400, 33800, 28900)
private val incomeExpense = listOf(
    "июн" to (650_000L to 398_000L),
    "июл" to (650_000L to 455_000L),
    "авг" to (720_000L to 512_000L),
    "сен" to (650_000L to 401_000L),
    "окт" to (650_000L to 389_000L),
    "ноя" to (650_000L to 368_200L),
)
private val cafeTrend12 = listOf(14100L, 15200, 14800, 16000, 15500, 17000, 18200, 21500, 23900, 27100, 29400, 33800)
private val monthLabels = listOf(AxisLabel(0, "1"), AxisLabel(9, "10"), AxisLabel(19, "20"), AxisLabel(30, "31"))

private fun cumulative(daily: List<Long>): List<Long> = daily.runningReduce(Long::plus)

private fun padded(values: List<Long>, size: Int): List<Long?> = values + List(size - values.size) { null }

private fun fmt(value: Long): String = value.toString().reversed().chunked(3).joinToString(" ⁠").reversed()

private fun trendOfLastSix(values: List<Long>): TrendLine {
    val last = values.takeLast(6).map(Long::toDouble)
    val mean = last.average()
    val slope = last.indices.sumOf { (it - 2.5) * (last[it] - mean) } / last.indices.sumOf { (it - 2.5) * (it - 2.5) }
    return TrendLine(values.size - 6, mean - slope * 2.5, mean + slope * 2.5)
}

@Composable
internal fun ColumnScope.LineChartSection() {
    val ext = MoneyTrackerTheme.extendedColors
    val colors = MoneyTrackerTheme.colors
    val now = cumulative(novDaily)
    val base = cumulative(octDaily)
    ChartCaption("Темп месяца — все расходы")
    LineChart(
        series = listOf(
            LineSeries(padded(now, 31), ext.chartExpense),
            LineSeries(base, colors.onSurfaceVariant, dashed = true, width = 1.5.dp, hollowDot = true),
        ),
        contentDescription = "Все расходы: накопленные траты по дням ноября против октября",
        modifier = Modifier.fillMaxWidth(),
        xLabels = monthLabels,
        todayIndex = 17,
        tooltip = { i -> ScrubTooltip("${i + 1} ноября", listOf("ноябрь · ${fmt(now.getOrElse(i) { 0 })} ֏", "октябрь · ${fmt(base[i])} ֏")) },
    )
    ChartCaption("Темп месяца — конверт «Кафе»")
    val cafeNow = cumulative(novCafe)
    LineChart(
        series = listOf(
            LineSeries(padded(cafeNow, 31), ext.chartExpense),
            LineSeries(cumulative(octCafe), colors.onSurfaceVariant, dashed = true, width = 1.5.dp, hollowDot = true),
        ),
        contentDescription = "Кафе: накопленные траты по дням ноября против октября",
        modifier = Modifier.fillMaxWidth(),
        xLabels = monthLabels,
        guides = listOf(ChartGuide(30_000, colors.primary, "распределено 30 000")),
        todayIndex = 17,
    )
    ChartCaption("Подсказка скраба")
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3)) {
        ScrubTooltip("12 ноября", listOf("ноябрь · 324 800 ֏", "октябрь · 315 300 ֏"))
        ScrubTooltip("Октябрь 2026", listOf("2 880 710 ֏"))
    }
    ChartCaption("Капитал — 12 месяцев, заливка")
    LineChart(
        series = listOf(LineSeries(capital, colors.primary, fill = true)),
        contentDescription = "Капитал с декабря 2025 по ноябрь 2026: рост с 2,41 до 3,02 млн ֏",
        modifier = Modifier.fillMaxWidth(),
        xLabels = listOf(AxisLabel(0, "дек 2025"), AxisLabel(3, "мар"), AxisLabel(7, "июл"), AxisLabel(11, "ноя")),
        height = 196.dp,
        todayIndex = 11,
        yMin = 2_300_000,
    )
    ChartCaption("Капитал — 24 месяца, прокрутка к прошлому")
    val longCapital = capital.map { it - 600_000 } + capital
    LineChart(
        series = listOf(LineSeries(longCapital, colors.primary, fill = true)),
        contentDescription = "Капитал за 24 месяца",
        modifier = Modifier.fillMaxWidth(),
        xLabels = (0 until 24 step 3).map { AxisLabel(it, capitalMonths[it % 12]) } + AxisLabel(23, "ноя"),
        height = 160.dp,
        todayIndex = 23,
        pointSpacing = 40.dp,
        yMin = 1_500_000,
    )
}

@Composable
internal fun ColumnScope.SparklineSection() {
    val ext = MoneyTrackerTheme.extendedColors
    val colors = MoneyTrackerTheme.colors
    ChartCaption("Темп 326×84 · капитал 120×40")
    Sparkline(
        series = listOf(
            LineSeries(padded(cumulative(novDaily), 31), ext.chartExpense),
            LineSeries(cumulative(octDaily), colors.onSurfaceVariant, dashed = true, width = 1.5.dp),
        ),
        modifier = Modifier.size(326.dp, 84.dp),
        dotIndex = 17,
        dotRingColor = colors.surfaceContainerLow,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space4), verticalAlignment = Alignment.CenterVertically) {
        Sparkline(listOf(LineSeries(capital, colors.primary, width = 2.dp)), Modifier.size(120.dp, 40.dp))
        BarChart(
            groups = incomeExpense.map { (label, pair) -> BarGroup(label, listOf(pair.first, pair.second)) },
            colors = listOf(ext.chartIncome, ext.chartExpense),
            contentDescription = "Доходы и расходы за 6 месяцев",
            modifier = Modifier.width(150.dp),
            height = 64.dp,
            compact = true,
        )
    }
}

@Composable
internal fun ColumnScope.BarChartSection() {
    val ext = MoneyTrackerTheme.extendedColors
    var category by remember { mutableIntStateOf(11) }
    ChartCaption("Категория по месяцам")
    BarChart(
        groups = cafeByMonth.mapIndexed { i, v -> BarGroup(capitalMonths[i], listOf(v), partial = i == 11) },
        colors = listOf(ext.chartExpense),
        contentDescription = "Кафе по месяцам, декабрь 2025 – ноябрь 2026",
        modifier = Modifier.fillMaxWidth(),
        selectedIndex = category,
        onSelect = { category = it },
        average = cafeByMonth.take(11).average().toLong(),
    )
    ChartCaption("Доходы и расходы")
    var month by remember { mutableIntStateOf(5) }
    BarChart(
        groups = incomeExpense.mapIndexed { i, (label, pair) -> BarGroup(label, listOf(pair.first, pair.second), partial = i == 5) },
        colors = listOf(ext.chartIncome, ext.chartExpense),
        contentDescription = "Доходы и расходы за июнь – ноябрь",
        modifier = Modifier.fillMaxWidth(),
        selectedIndex = month,
        onSelect = { month = it },
        height = 186.dp,
    )
    ChartCaption("Доходы и расходы — 12 месяцев, прокрутка")
    val year = (capitalMonths.take(6).map { it to (620_000L to 430_000L) } + incomeExpense)
    BarChart(
        groups = year.mapIndexed { i, (label, pair) -> BarGroup(label, listOf(pair.first, pair.second), partial = i == 11) },
        colors = listOf(ext.chartIncome, ext.chartExpense),
        contentDescription = "Доходы и расходы за 12 месяцев",
        modifier = Modifier.fillMaxWidth(),
        selectedIndex = 11,
        height = 186.dp,
        groupWidth = 54.dp,
    )
}

@Composable
internal fun ColumnScope.TrendBarsSection() {
    val six = cafeTrend12.takeLast(6)
    ChartCaption("6 месяцев 96×36 · 12 месяцев 120×36 · виджет 64×28")
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space6), verticalAlignment = Alignment.Bottom) {
        TrendBars(six, Modifier.width(96.dp), trend = trendOfLastSix(six))
        TrendBars(cafeTrend12, Modifier.width(120.dp), trend = trendOfLastSix(cafeTrend12), strongFrom = 6, barWidth = 7.dp)
        TrendBars(six, Modifier.width(64.dp), strongFrom = 5, strongAlpha = 1f, weakAlpha = 0.45f, barWidth = 8.dp, height = 28.dp)
    }
    Text(withCurrencyGlyphs("Кафе · +3 000 ֏ в месяц"), style = MoneyTrackerTheme.typography.bodySmall, color = MoneyTrackerTheme.colors.onSurfaceVariant)
}

@Composable
private fun ChartCaption(text: String) {
    Text(text.uppercase(), style = MoneyTrackerTheme.typography.labelSmall, color = MoneyTrackerTheme.colors.onSurfaceVariant)
}
