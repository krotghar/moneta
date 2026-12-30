package app.moneta.feature.currency.ios

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.model.rate.ExchangeRate
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round

private val monthsShort = listOf("янв", "фев", "мар", "апр", "май", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
private const val MOST_STEPS = 4

/** Round marks around [low]..[high], two to five of them; [decimals] — how many places the step has. */
internal class RateScale(low: Double, high: Double) {
    private val step: Double
    val marks: List<Double>
    val decimals: Int

    init {
        // A rate that has not moved lies in the middle of its scale.
        val room = if (high > low) 0.0 else abs(low).coerceAtLeast(1e-6) * 0.01
        val (from, to) = (low - room) to (high + room)
        val power = 10.0.pow(floor(log10((to - from) / MOST_STEPS)))
        step = listOf(1.0, 2.0, 2.5, 5.0, 10.0, 20.0).map { it * power }.first { ceil(to / it - SLACK) - floor(from / it + SLACK) <= MOST_STEPS }
        val first = floor(from / step + SLACK).toLong()
        val last = ceil(to / step - SLACK).toLong()
        marks = (first..last).map { it * step }
        decimals = (0..MOST_DECIMALS).first { places -> (step * 10.0.pow(places)).let { abs(it - round(it)) < SLACK } || places == MOST_DECIMALS }
    }

    fun label(mark: Double): String {
        val scaled = round(mark * 10.0.pow(decimals)).toLong()
        val digits = abs(scaled).toString().padStart(decimals + 1, '0')
        val whole = digits.dropLast(decimals)
        return (if (scaled < 0) "\u2212" else "") + if (decimals == 0) whole else "$whole,${digits.takeLast(decimals)}"
    }

    private companion object {
        const val SLACK = 1e-6
        const val MOST_DECIMALS = 8
    }
}

/** The days under the line: the first, the one in the middle and the last. */
internal fun chartMonths(first: LocalDate, last: LocalDate): List<Pair<Float, String>> {
    val days = first.daysUntil(last)
    fun name(day: LocalDate) = monthsShort[day.month.ordinal]
    val middle = LocalDate.fromEpochDays(first.toEpochDays() + days / 2)
    val names = listOf(0f to name(first), 0.5f to name(middle), 1f to name(last))
    // Within a month the names say nothing: the days do.
    return if (days >= SHORT_HISTORY) names else listOf(0f to "${first.day} ${name(first)}", 1f to "${last.day} ${name(last)}")
}

private const val SHORT_HISTORY = 62

/** The rate over the days of [rates], the oldest first: a line with a dot at its end. */
@Composable
internal fun RateChart(rates: List<ExchangeRate>, spoken: String, modifier: Modifier = Modifier) {
    val colors = IosTheme.colors
    val measurer = rememberTextMeasurer()
    val label = TextStyle(fontSize = 12.sp, color = colors.secondary)
    val points = remember(rates) {
        val span = rates.first().date.daysUntil(rates.last().date).coerceAtLeast(1)
        rates.map { rates.first().date.daysUntil(it.date).toFloat() / span to it.rate.toString().toDouble() }
    }
    val scale = remember(points) { RateScale(points.minOf { it.second }, points.maxOf { it.second }) }
    val months = remember(rates) { chartMonths(rates.first().date, rates.last().date) }
    Canvas(modifier.fillMaxWidth().height(190.dp).clearAndSetSemantics { contentDescription = spoken }) {
        val names = scale.marks.map { it to measurer.measure(scale.label(it), label) }
        val right = size.width - names.maxOf { it.second.size.width } - 8.dp.toPx()
        val under = 22.dp.toPx()
        val top = 8.dp.toPx()
        val bottom = size.height - under
        val (low, high) = scale.marks.first() to scale.marks.last()
        fun y(value: Double) = (bottom - (value - low) / (high - low) * (bottom - top)).toFloat()
        names.forEach { (mark, name) ->
            drawLine(colors.separator, Offset(0f, y(mark)), Offset(right, y(mark)), 0.5.dp.toPx())
            drawText(name, topLeft = Offset(size.width - name.size.width, y(mark) - name.size.height / 2f))
        }
        months.forEach { (place, text) ->
            val name = measurer.measure(text, label)
            drawText(name, topLeft = Offset((right * place - name.size.width * place), size.height - name.size.height))
        }
        val line = Path()
        points.forEachIndexed { index, (x, value) -> if (index == 0) line.moveTo(x * right, y(value)) else line.lineTo(x * right, y(value)) }
        drawPath(line, colors.tint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(colors.tint, 4.dp.toPx(), Offset(points.last().first * right, y(points.last().second)))
    }
}
