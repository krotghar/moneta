package app.moneta.feature.accounts.card

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.chart.AxisLabel
import app.moneta.core.designsystem.chart.LineChart
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.chart.ScrubTooltip
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.roundToWholeUnits
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.CurrencyMinorUnits
import kotlinx.datetime.YearMonth
import kotlin.math.pow

/** Months under the points: the first one and where a new month starts, unless the last label is right before it. */
internal fun monthLabels(points: List<BalancePoint>): List<AxisLabel> {
    val labels = mutableListOf<AxisLabel>()
    points.forEachIndexed { index, point ->
        val starts = index == 0 || points[index - 1].date.month != point.date.month
        if (!starts) return@forEachIndexed
        // The first label is pushed right by the edge, so it gives way to a month starting close after it.
        if (labels.singleOrNull()?.index == 0 && index < 2) labels.clear()
        val month = RuDates.monthName(YearMonth(point.date.year, point.date.month), point.date.year)
        labels += AxisLabel(index, month.take(3).lowercase())
    }
    return labels
}

@Composable
internal fun AccountBalanceChart(history: BalanceHistory, modifier: Modifier = Modifier) {
    val points = history.points
    if (points.size < 2) return
    val unit = 10.0.pow(CurrencyMinorUnits.of(history.currency)).toLong()
    val values = points.map { roundToWholeUnits(it.minor, history.currency) / unit }
    fun amount(minor: Long) = formatAmount(minor, history.currency, AmountSign.Auto)
    LineChart(
        series = listOf(LineSeries(values, MonetaTheme.colors.primary, width = 2.dp)),
        contentDescription = "Остаток с ${RuDates.dayMonth(points.first().date)}: " +
            "было ${amount(points.first().minor)}, сейчас ${amount(points.last().minor)}",
        modifier = modifier.fillMaxWidth(),
        xLabels = monthLabels(points),
        height = 96.dp,
        yMin = if (values.all { it >= 0 }) 0 else null,
        tooltip = { index ->
            points.getOrNull(index)?.let { ScrubTooltip(RuDates.dayMonth(it.date), listOf(amount(it.minor))) }
        },
    )
}
