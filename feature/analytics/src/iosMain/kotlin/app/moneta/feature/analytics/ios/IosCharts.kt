package app.moneta.feature.analytics.ios

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.chart.compactAmountLabel
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.tabular
import kotlin.math.ceil

internal object ChartColors {
    val expense: Color @Composable get() = if (IosTheme.colors.dark) Color(0xFF8F9CE0) else Color(0xFF4C5FA8)
    val income: Color @Composable get() = IosTheme.colors.income
}

private const val LARGEST_LABEL = 16f
private val LabelGap = 6.dp
private const val INTERVALS = 3
private const val DIMMED = 0.4f

/** Round marks at equal steps of 1, 2 or 5 × 10ⁿ, the first and the last around the values: their short names stay exact. */
internal fun chartTicks(low: Long, high: Long): List<Long> {
    val step = generateSequence(1L) { it * 10 }.flatMap { sequenceOf(it, it * 2, it * 5) }.first { high - low <= it * INTERVALS }
    val from = low.floorDiv(step) * step
    val to = maxOf(-(-high).floorDiv(step) * step, from + step)
    return (from..to step step).toList()
}

/** The labels grow with the text only so far: the drawing needs the width. */
@Composable
internal fun labelStyle(): TextStyle {
    val style = IosTheme.type.caption.tabular()
    return if (style.fontSize.value <= LARGEST_LABEL) style else style.copy(fontSize = LARGEST_LABEL.sp, lineHeight = (LARGEST_LABEL * 1.2f).sp)
}

/** The scale of a chart: round marks at equal steps, their labels on the right, [plot] — the width left for the drawing. */
private class Scale(val ticks: List<Long>, val labels: List<TextLayoutResult>, size: Size, bottom: Float, private val top: Float, gap: Float) {
    private val low = ticks.first()
    private val high = ticks.last()
    private val floor = size.height - bottom
    val plot = size.width - labels.maxOf { it.size.width } - gap

    fun y(value: Long): Float = floor - (value - low).toFloat() / (high - low).coerceAtLeast(1) * (floor - top)
    val zero: Float get() = y(0L.coerceIn(low, high))
}

private fun DrawScope.scale(ticks: List<Long>, format: (Long) -> String, measurer: TextMeasurer, style: TextStyle, below: Boolean): Scale {
    val labels = ticks.map { measurer.measure(format(it), style) }
    val line = labels.first().size.height.toFloat()
    return Scale(ticks, labels, size, if (below) line + LabelGap.toPx() else line / 2, line / 2, LabelGap.toPx())
}

private fun DrawScope.drawGrid(scale: Scale, line: Color) = scale.ticks.zip(scale.labels).forEach { (tick, label) ->
    val y = scale.y(tick)
    drawLine(line, Offset(0f, y), Offset(scale.plot, y), 0.5.dp.toPx())
    drawText(label, topLeft = Offset(size.width - label.size.width, y - label.size.height / 2))
}

/** A label under the drawing, inside its width. */
private fun DrawScope.drawBelow(label: TextLayoutResult, x: Float, width: Float) =
    drawText(label, topLeft = Offset((x - label.size.width / 2f).coerceIn(0f, (width - label.size.width).coerceAtLeast(0f)), size.height - label.size.height))

/** Bars by months, one or two in a group; the chosen group is bright. [spoken] — a phrase for the whole of it. */
@Composable
internal fun BarsChart(
    groups: List<List<Long>>,
    labels: List<String>,
    colors: List<Color>,
    selected: Int?,
    spoken: String,
    height: Dp = 170.dp,
    onSelect: ((Int) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    val style = labelStyle().copy(color = IosTheme.colors.secondary)
    val line = IosTheme.colors.separator
    val select by rememberUpdatedState(onSelect)
    val ticks = remember(groups) { groups.flatten().let { chartTicks(minOf(it.min(), 0), maxOf(it.max(), 1)) } }
    var plot by remember { mutableStateOf(0f) }
    val taps = if (onSelect == null) Modifier else Modifier.pointerInput(groups.size) {
        detectTapGestures { at -> if (plot > 0 && at.x < plot) select?.invoke((at.x / plot * groups.size).toInt().coerceIn(groups.indices)) }
    }
    Canvas(Modifier.fillMaxWidth().height(height).then(taps).clearAndSetSemantics { contentDescription = spokenAmount(spoken) }) {
        val scale = scale(ticks, ::compactAmountLabel, measurer, style, below = true)
        plot = scale.plot
        drawGrid(scale, line)
        val step = scale.plot / groups.size
        val gap = 1.dp.toPx()
        val width = minOf(22.dp.toPx(), (step * 0.72f - gap * (colors.size - 1)) / colors.size)
        val names = labels.map { measurer.measure(it, style) }
        val every = ceil(names.maxOf { it.size.width } / (step * 0.96f)).toInt().coerceAtLeast(1)
        groups.forEachIndexed { index, values ->
            val center = step * (index + 0.5f)
            val start = center - (width * values.size + gap * (values.size - 1)) / 2
            values.forEachIndexed { place, value ->
                val y = scale.y(value)
                val top = minOf(y, scale.zero)
                val tall = maxOf(y, scale.zero) - top
                drawRoundRect(
                    colors[place].copy(alpha = if (selected == null || index == selected) 1f else DIMMED),
                    Offset(start + place * (width + gap), top),
                    Size(width, tall),
                    CornerRadius(minOf(3.dp.toPx(), tall / 2)),
                )
            }
            if ((groups.lastIndex - index) % every == 0) drawBelow(names[index], center, scale.plot)
        }
    }
}

/**
 * A line, and with [base] a dashed one it is compared with; a dot is at its last value. A finger on it shows [point] of the nearest
 * day or month instead of [legend]; without a legend the last one is shown. [guide] — a level across, with its name in the legend.
 */
@Composable
internal fun LinesChart(
    values: List<Long?>,
    spoken: String,
    base: List<Long> = emptyList(),
    guide: Long? = null,
    count: Int = values.size,
    labels: List<Pair<Int, String>> = emptyList(),
    height: Dp = 160.dp,
    ticks: List<Long> = remember(values, base, guide) { chartTicks(0, maxOf((values.filterNotNull() + base + listOfNotNull(guide)).maxOrNull() ?: 1, 1)) },
    format: (Long) -> String = ::compactAmountLabel,
    color: Color = ChartColors.expense,
    legend: List<LegendUi> = emptyList(),
    point: ((Int) -> String)? = null,
) {
    val measurer = rememberTextMeasurer()
    val colors = IosTheme.colors
    val style = labelStyle().copy(color = colors.secondary)
    val link = LocalScrollLink.current
    var plot by remember { mutableStateOf(0f) }
    var touched by remember(values) { mutableStateOf<Int?>(null) }
    val indices = values.indices
    fun touch(x: Float) {
        if (plot <= 0 || indices.isEmpty()) return
        val index = (x / plot * (count - 1) + 0.5f).toInt().coerceIn(0, maxOf(indices.last, base.lastIndex))
        if (index != touched) Haptics.selection()
        touched = index
    }
    val touches = if (point == null) Modifier else Modifier
        .pointerInput(values) { detectTapGestures { if (touched == null) touch(it.x) else touched = null } }
        .pointerInput(values) {
            val end = {
                link.onHold(false)
                touched = null
            }
            detectHorizontalDragGestures(onDragStart = { link.onHold(true); touch(it.x) }, onDragEnd = end, onDragCancel = end) { change, _ -> touch(change.position.x) }
        }
    if (point != null) DisposableEffect(link) { onDispose { link.onHold(false) } }
    Column(Modifier.clearAndSetSemantics { contentDescription = spokenAmount(spoken) }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(height).then(touches)) {
            val scale = scale(ticks, format, measurer, style, below = labels.isNotEmpty())
            plot = scale.plot
            drawGrid(scale, colors.separator)
            fun at(index: Int, value: Long) = Offset(if (count < 2) 0f else index * scale.plot / (count - 1), scale.y(value))
            fun trace(line: List<Long?>) = Path().apply {
                var open = false
                line.forEachIndexed { index, value ->
                    if (value == null) return@forEachIndexed run { open = false }
                    val place = at(index, value)
                    if (open) lineTo(place.x, place.y) else moveTo(place.x, place.y)
                    open = true
                }
            }
            val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            if (guide != null) drawLine(colors.tint, Offset(0f, scale.y(guide)), Offset(scale.plot, scale.y(guide)), 1.5.dp.toPx())
            if (base.isNotEmpty()) drawPath(trace(base), colors.tertiary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dashes))
            drawPath(trace(values), color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val shown = touched
            if (shown != null) {
                val x = at(shown, ticks.first()).x
                drawLine(colors.secondary, Offset(x, scale.y(ticks.last())), Offset(x, scale.y(ticks.first())), 1.dp.toPx())
            }
            val dot = shown ?: values.indexOfLast { it != null }
            values.getOrNull(dot)?.let { drawCircle(color, 4.5.dp.toPx(), at(dot, it)) }
            labels.forEach { (index, text) -> drawBelow(measurer.measure(text, style), at(index, ticks.first()).x, scale.plot) }
        }
        val shown = touched
        if (shown != null && point != null) {
            WordsText(point(shown), IosTheme.type.footnote.tabular(), colors.label)
        } else if (legend.isNotEmpty()) {
            Legend(legend)
        } else if (point != null) {
            WordsText(point(values.indexOfLast { it != null }.coerceAtLeast(0)), IosTheme.type.footnote.tabular(), colors.secondary)
        }
    }
}

internal data class LegendUi(val text: String, val color: Color, val dashed: Boolean = false)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Legend(marks: List<LegendUi>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        marks.forEach { mark ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (mark.dashed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { repeat(2) { Box(Modifier.size(6.dp, 3.dp).background(mark.color, CircleShape)) } }
                } else {
                    Box(Modifier.size(14.dp, 3.dp).background(mark.color, CircleShape))
                }
                WordsText(mark.text, IosTheme.type.footnote.tabular(), IosTheme.colors.secondary)
            }
        }
    }
}
