package app.moneta.core.designsystem.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.theme.Elevation
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import kotlin.math.roundToInt

/**
 * One line of a [LineChart] or [Sparkline]. [values] are in whole units of the currency, the index is the x position;
 * `null` leaves a gap (days after today). Lines are monotone cubic.
 */
@Immutable
data class LineSeries(
    val values: List<Long?>,
    val color: Color,
    val dashed: Boolean = false,
    val width: Dp = 2.5.dp,
    /** Area under the line, from the line colour to transparent (capital, reserve). */
    val fill: Boolean = false,
    /** Dot at the [LineChart] `todayIndex`: filled with [color] for the main series, hollow for a base. */
    val hollowDot: Boolean = false,
)

/** Horizontal reference line across the plot: «распределено», an average. */
@Immutable
data class ChartGuide(val value: Long, val color: Color, val label: String? = null, val dashed: Boolean = false)

/** X axis label under the point [index]. */
@Immutable
data class AxisLabel(val index: Int, val text: String)

private val PlotTopPadding = 6.dp
private val XAxisHeight = 24.dp
private val XLabelGap = 6.dp
private val YLabelGap = 6.dp
private val FitInset = 4.dp
private val ScrollInset = 8.dp
private val TooltipGap = 10.dp
private val TooltipAnchorGap = 6.dp

/**
 * Line chart on the user's Chart library: monotone cubic lines, Y axis labels on the right ([yLabel], «250к»), X
 * labels under the plot, optional [guides], a dotted vertical line at [todayIndex] with dots on every series there
 * (the line is left out when [todayIndex] is the last point: there is no future to separate). Series are drawn from
 * the last to the first, so the first one is on top.
 *
 * While a finger or the mouse (pressed or not) is on the plot, a vertical marker and dots follow it, snapped to the nearest
 * index, and [tooltip] content is shown in a [ScrubTooltip] beside the marker; releasing hides both. No single tap.
 *
 * [pointSpacing] `null` fits all points into the width; a value makes the plot wider than the screen, scrollable
 * horizontally and initially scrolled to the end (the latest period); the Y labels stay in place. The Y range always
 * includes 0 unless [yMin] is given; the top is the round tick at or above the data, the guides and [yMax].
 *
 * Scrub vs scroll: a fitting chart starts the scrub on press, and a vertical drag of the screen (a parent scroll
 * consuming the pointer) cancels it. A scrollable chart scrolls on a drag and starts the scrub after a long press
 * without moving; from then on the moves belong to the scrub until release.
 *
 * Pass [scrollState] to scroll two charts together. With [pointDescription], TalkBack and the arrow keys step the
 * marker and the tooltip through the points ([indexSelection]) and read that text for the current one.
 */
@Composable
fun LineChart(
    series: List<LineSeries>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    xLabels: List<AxisLabel> = emptyList(),
    height: Dp = 200.dp,
    guides: List<ChartGuide> = emptyList(),
    todayIndex: Int? = null,
    pointSpacing: Dp? = null,
    yMin: Long? = null,
    yMax: Long? = null,
    yLabel: (Long) -> String = ::compactAmountLabel,
    tooltip: (@Composable (index: Int) -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(Int.MAX_VALUE),
    pointDescription: ((Int) -> String)? = null,
) {
    val colors = MonetaTheme.colors
    val labelStyle = MonetaTheme.typography.bodySmall.copy(color = colors.onSurfaceVariant, fontFeatureSettings = "tnum")
    val guideStyle = MonetaTheme.typography.labelSmall
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val pointCount = series.maxOfOrNull { it.values.size } ?: 0
    val ticks = remember(series, guides, yMin, yMax) { lineTicks(series, guides, yMin, yMax) }
    val tickLabels = remember(ticks, yLabel) { ticks.map(yLabel) }
    val labelAreaWidth = remember(tickLabels, labelStyle, measurer, density) {
        with(density) { tickLabels.maxOf { measurer.measure(it, labelStyle).size.width }.toDp() } + YLabelGap
    }
    var scrubIndex by remember { mutableStateOf<Int?>(null) }
    var stepped by remember { mutableStateOf<Int?>(null) }
    val selection = if (pointDescription != null) {
        Modifier.indexSelection(pointCount, scrubIndex, pointDescription) {
            scrubIndex = it
            stepped = it
        }
    } else {
        Modifier
    }

    BoxWithConstraints(modifier.height(height).semantics { this.contentDescription = contentDescription }.then(selection)) {
        val viewport = (maxWidth - labelAreaWidth).coerceAtLeast(0.dp)
        val inset = if (pointSpacing == null) FitInset else ScrollInset
        val contentWidth = if (pointSpacing == null) viewport else maxOf(viewport, inset * 2 + pointSpacing * (pointCount - 1).coerceAtLeast(0))
        val scrollable = contentWidth > viewport
        val geometry = with(density) {
            LineGeometry(
                insetPx = inset.toPx(),
                spacingPx = if (pointCount > 1) (contentWidth - inset * 2).toPx() / (pointCount - 1) else 0f,
                plotTopPx = PlotTopPadding.toPx(),
                plotBottomPx = (height - XAxisHeight).toPx(),
                lo = ticks.first(),
                hi = ticks.last(),
            )
        }
        val selected = stepped
        if (scrollable && selected != null) {
            val viewportPx = with(density) { viewport.toPx() }
            LaunchedEffect(selected, geometry, viewportPx) {
                val x = geometry.x(selected)
                scrollState.reveal(x - geometry.insetPx, x + geometry.insetPx, viewportPx)
                stepped = null
            }
        }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.fillMaxSize().then(if (scrollable) Modifier.horizontalScroll(scrollState) else Modifier)) {
                    Canvas(
                        Modifier.width(contentWidth).fillMaxHeight().scrubGestures(
                            key = geometry,
                            holdToStart = scrollable,
                            onMove = { x -> if (pointCount > 0) scrubIndex = nearestPointIndex(x, geometry.insetPx, geometry.spacingPx.coerceAtLeast(1f), pointCount) },
                            onEnd = { scrubIndex = null },
                        ).hoverGestures(
                            key = geometry,
                            onMove = { x -> if (pointCount > 0) scrubIndex = nearestPointIndex(x, geometry.insetPx, geometry.spacingPx.coerceAtLeast(1f), pointCount) },
                            onEnd = { scrubIndex = null },
                        ),
                    ) {
                        drawLinePlot(
                            series = series,
                            geometry = geometry,
                            ticks = ticks,
                            guides = guides,
                            todayIndex = todayIndex,
                            scrubIndex = scrubIndex,
                            pointCount = pointCount,
                            palette = LinePalette(colors.outlineVariant, colors.outline, colors.onSurface, colors.surface),
                        )
                        drawXLabels(xLabels, geometry, measurer, labelStyle)
                        drawGuideLabels(guides, geometry, measurer, guideStyle)
                    }
                }
                val index = scrubIndex
                if (tooltip != null && index != null) {
                    val markerX = geometry.x(index) - if (scrollable) scrollState.value else 0
                    val anchorY = series.firstNotNullOfOrNull { it.values.getOrNull(index) }?.let(geometry::y)
                        ?: (geometry.plotTopPx + geometry.plotBottomPx) / 2
                    ScrubOverlay(markerX, anchorY, geometry.plotBottomPx) { tooltip(index) }
                }
            }
            Canvas(Modifier.width(labelAreaWidth).fillMaxHeight()) {
                drawYLabels(ticks, tickLabels, measurer, labelStyle) { geometry.y(it) }
            }
        }
    }
}

/** Mini line without axes and labels for the summary widgets; [dotIndex] marks one point of the first series. */
@Composable
fun Sparkline(
    series: List<LineSeries>,
    modifier: Modifier = Modifier,
    dotIndex: Int? = null,
    dotRingColor: Color? = null,
) {
    val ring = dotRingColor ?: MonetaTheme.colors.surface
    Canvas(modifier) {
        val values = series.flatMap { it.values.filterNotNull() }
        if (values.isEmpty()) return@Canvas
        val pointCount = series.maxOf { it.values.size }
        val padding = if (dotIndex != null) SparkDotRadius + DotRing else (series.maxOf { it.width } / 2)
        val lo = values.min()
        val geometry = LineGeometry(
            insetPx = 0f,
            spacingPx = if (pointCount > 1) size.width / (pointCount - 1) else 0f,
            plotTopPx = padding.toPx(),
            plotBottomPx = size.height - padding.toPx(),
            lo = lo,
            hi = maxOf(values.max(), lo + 1),
        )
        series.asReversed().forEach { drawSeries(it, geometry) }
        val first = series.firstOrNull() ?: return@Canvas
        val value = dotIndex?.let { first.values.getOrNull(it) } ?: return@Canvas
        drawDot(Offset(geometry.x(dotIndex), geometry.y(value)), first.color, ring, SparkDotRadius, hollow = false)
    }
}

/** `inverse-surface` plate of the scrub: bold [title] (the date) and one or two [lines]. Currency glyphs handled. */
@Composable
fun ScrubTooltip(title: String, lines: List<String>, modifier: Modifier = Modifier) {
    val colors = MonetaTheme.colors
    val style = MonetaTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
    Column(
        modifier
            .shadow(Elevation.level1, MtShapes.sm)
            .background(colors.inverseSurface, MtShapes.sm)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(withCurrencyGlyphs(title), style = style.copy(fontWeight = FontWeight.SemiBold), color = colors.inverseOnSurface, maxLines = 1, softWrap = false)
        lines.forEachIndexed { i, line ->
            Text(
                withCurrencyGlyphs(line),
                style = style,
                color = colors.inverseOnSurface.copy(alpha = if (i == 0) 1f else 0.8f),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun ScrubOverlay(markerX: Float, anchorY: Float, plotBottom: Float, content: @Composable () -> Unit) {
    Layout(content = content, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val placeable = measurables.firstOrNull()?.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (placeable == null) return@layout
            val gap = TooltipGap.toPx()
            val right = markerX + gap
            val left = if (right + placeable.width <= constraints.maxWidth) right else markerX - gap - placeable.width
            val below = anchorY + TooltipAnchorGap.toPx()
            val top = if (below + placeable.height <= plotBottom) below else anchorY - TooltipAnchorGap.toPx() - placeable.height
            placeable.place(
                left.roundToInt().coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0)),
                top.roundToInt().coerceIn(0, (constraints.maxHeight - placeable.height).coerceAtLeast(0)),
            )
        }
    }
}

internal data class LineGeometry(
    val insetPx: Float,
    val spacingPx: Float,
    val plotTopPx: Float,
    val plotBottomPx: Float,
    val lo: Long,
    val hi: Long,
) {
    fun x(index: Int): Float = insetPx + index * spacingPx
    fun y(value: Long): Float = plotBottomPx - (value - lo).toFloat() / (hi - lo).coerceAtLeast(1) * (plotBottomPx - plotTopPx)
}

private class LinePalette(val grid: Color, val today: Color, val scrub: Color, val ring: Color)

private val DotRadius = 5.dp
private val HollowDotRadius = 3.5.dp
private val SparkDotRadius = 4.dp
private val DotRing = 2.dp

private fun lineTicks(series: List<LineSeries>, guides: List<ChartGuide>, yMin: Long?, yMax: Long?): List<Long> {
    val values = series.flatMap { it.values.filterNotNull() } + guides.map { it.value }
    val lo = yMin ?: minOf(0L, values.minOrNull() ?: 0L)
    val hi = maxOf(values.maxOrNull() ?: lo, yMax ?: lo)
    return niceTicks(lo, hi)
}

private fun DrawScope.drawLinePlot(
    series: List<LineSeries>,
    geometry: LineGeometry,
    ticks: List<Long>,
    guides: List<ChartGuide>,
    todayIndex: Int?,
    scrubIndex: Int?,
    pointCount: Int,
    palette: LinePalette,
) {
    ticks.forEach { tick ->
        val y = geometry.y(tick)
        drawLine(palette.grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
    }
    if (todayIndex != null && todayIndex < pointCount - 1) {
        val x = geometry.x(todayIndex)
        drawLine(
            palette.today,
            Offset(x, 0f),
            Offset(x, geometry.plotBottomPx),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())),
        )
    }
    guides.forEach { guide ->
        val y = geometry.y(guide.value)
        drawLine(
            guide.color,
            Offset(0f, y),
            Offset(size.width, y),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = if (guide.dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())) else null,
        )
    }
    series.asReversed().forEach { drawSeries(it, geometry) }
    if (todayIndex != null) drawDotsAt(todayIndex, series, geometry, palette.ring)
    if (scrubIndex != null) {
        val x = geometry.x(scrubIndex)
        drawLine(palette.scrub, Offset(x, 0f), Offset(x, geometry.plotBottomPx), strokeWidth = 1.dp.toPx())
        drawDotsAt(scrubIndex, series, geometry, palette.ring)
    }
}

private fun DrawScope.drawDotsAt(index: Int, series: List<LineSeries>, geometry: LineGeometry, ring: Color) {
    series.asReversed().forEach { s ->
        val value = s.values.getOrNull(index) ?: return@forEach
        val center = Offset(geometry.x(index), geometry.y(value))
        drawDot(center, s.color, ring, if (s.hollowDot) HollowDotRadius else DotRadius, s.hollowDot)
    }
}

private fun DrawScope.drawDot(center: Offset, color: Color, ring: Color, radius: Dp, hollow: Boolean) {
    if (hollow) {
        drawCircle(ring, radius.toPx(), center)
        drawCircle(color, radius.toPx(), center, style = Stroke(1.5.dp.toPx()))
    } else {
        drawCircle(color, radius.toPx(), center)
        drawCircle(ring, radius.toPx(), center, style = Stroke(DotRing.toPx()))
    }
}

internal fun DrawScope.drawSeries(series: LineSeries, geometry: LineGeometry) {
    val runs = mutableListOf<MutableList<Offset>>()
    var current: MutableList<Offset>? = null
    series.values.forEachIndexed { i, value ->
        if (value == null) {
            current = null
        } else {
            val run = current ?: mutableListOf<Offset>().also { runs += it; current = it }
            run += Offset(geometry.x(i), geometry.y(value))
        }
    }
    val stroke = Stroke(
        width = series.width.toPx(),
        cap = if (series.dashed) StrokeCap.Butt else StrokeCap.Round,
        join = StrokeJoin.Round,
        pathEffect = if (series.dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null,
    )
    runs.forEach { points ->
        if (points.size == 1) {
            drawCircle(series.color, series.width.toPx() / 2, points.first())
            return@forEach
        }
        val path = monotoneCubicPath(points)
        if (series.fill) {
            val base = geometry.y(geometry.lo)
            val area = Path().apply {
                addPath(path)
                lineTo(points.last().x, base)
                lineTo(points.first().x, base)
                close()
            }
            drawPath(
                area,
                Brush.verticalGradient(
                    listOf(series.color.copy(alpha = 0.16f), series.color.copy(alpha = 0f)),
                    startY = geometry.plotTopPx,
                    endY = base,
                ),
            )
        }
        drawPath(path, series.color, style = stroke)
    }
}

private fun monotoneCubicPath(points: List<Offset>): Path {
    val xs = FloatArray(points.size) { points[it].x }
    val ys = FloatArray(points.size) { points[it].y }
    val d = monotoneCubicTangents(xs, ys)
    return Path().apply {
        moveTo(xs[0], ys[0])
        for (i in 0 until points.size - 1) {
            val dx = xs[i + 1] - xs[i]
            cubicTo(xs[i] + dx / 3f, ys[i] + dx * d[i] / 3f, xs[i + 1] - dx / 3f, ys[i + 1] - dx * d[i + 1] / 3f, xs[i + 1], ys[i + 1])
        }
    }
}

private fun DrawScope.drawXLabels(labels: List<AxisLabel>, geometry: LineGeometry, measurer: TextMeasurer, style: TextStyle) {
    labels.forEach { label ->
        val layout = measurer.measure(label.text, style)
        val left = (geometry.x(label.index) - layout.size.width / 2f)
            .coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
        drawText(layout, topLeft = Offset(left, geometry.plotBottomPx + XLabelGap.toPx()))
    }
}

private fun DrawScope.drawGuideLabels(guides: List<ChartGuide>, geometry: LineGeometry, measurer: TextMeasurer, style: TextStyle) {
    guides.forEach { guide ->
        val text = guide.label ?: return@forEach
        val layout = measurer.measure(text, style.copy(color = guide.color))
        drawText(layout, topLeft = Offset(geometry.insetPx, geometry.y(guide.value) - 2.dp.toPx() - layout.size.height))
    }
}

internal fun DrawScope.drawYLabels(
    ticks: List<Long>,
    labels: List<String>,
    measurer: TextMeasurer,
    style: TextStyle,
    y: (Long) -> Float,
) {
    ticks.forEachIndexed { i, tick ->
        val layout = measurer.measure(labels[i], style)
        drawText(layout, topLeft = Offset(YLabelGap.toPx(), y(tick) - layout.size.height / 2f))
    }
}
