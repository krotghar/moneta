package app.moneta.core.designsystem.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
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
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Radius

/**
 * One x position of a [BarChart]: one value (category by month) or two (income, expense), in whole units.
 * [partial] — the current unfinished period: its LAST bar is drawn as a dashed outline on `surface`.
 */
@Immutable
data class BarGroup(val label: String, val values: List<Long>, val partial: Boolean = false)

private val BarPlotTop = 4.dp
private val BarAxisHeight = 22.dp
private val BarLabelGap = 6.dp
private val BarYLabelGap = 6.dp
private val SingleBarWidth = 18.dp
private val PairBarWidth = 16.dp
private val PairGap = 2.dp
private val CompactPairGap = 1.dp
private val SelectedColumnPadding = 5.dp

/**
 * Bars by period. [colors] — one per value of a group (`chartExpense`; or `chartIncome`, `chartExpense`).
 * With one value per group, unselected bars are drawn at 0.45 alpha and the [selectedIndex] one at full; with two
 * values unselected pairs are at 0.5, the selected pair stands on a `surface-container-high` column and its label
 * is bold (as on the canvas «Доходы и расходы»). Without [selectedIndex] everything is at full alpha.
 * Tap on a group calls [onSelect]. [average] — dashed `on-surface` horizontal line. Y labels on the right.
 * [groupWidth] `null` fits the width; a value makes the chart scrollable, initially scrolled to the end; the Y labels
 * stay in place. [compact] — no axes and labels (summary widget), bars relative to the maximum, a baseline at the
 * bottom. Pass [scrollState] to scroll two charts together. With [onSelect], TalkBack and the arrow keys move the
 * selection too ([indexSelection]); [groupDescription] is what is read for the selected group. [tooltip] — content of a
 * [ScrubTooltip] over the group under the mouse.
 */
@Composable
fun BarChart(
    groups: List<BarGroup>,
    colors: List<Color>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    selectedIndex: Int? = null,
    onSelect: ((Int) -> Unit)? = null,
    average: Long? = null,
    height: Dp = 172.dp,
    groupWidth: Dp? = null,
    compact: Boolean = false,
    yLabel: (Long) -> String = ::compactAmountLabel,
    scrollState: ScrollState = rememberScrollState(Int.MAX_VALUE),
    groupDescription: (Int) -> String = { index -> "${groups[index].label}: ${groups[index].values.joinToString(", ", transform = yLabel)}" },
    tooltip: (@Composable (index: Int) -> Unit)? = null,
) {
    val scheme = MonetaTheme.colors
    val labelStyle = MonetaTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant, fontFeatureSettings = "tnum")
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val maxValue = maxOf(groups.maxOfOrNull { g -> g.values.maxOrNull() ?: 0L } ?: 0L, average ?: 0L)
    val ticks = remember(maxValue, compact) { if (compact) listOf(0L, maxOf(maxValue, 1L)) else niceTicks(0, maxValue) }
    val tickLabels = remember(ticks, yLabel) { ticks.map(yLabel) }
    val labelAreaWidth = if (compact) {
        0.dp
    } else {
        remember(tickLabels, labelStyle, measurer, density) {
            with(density) { tickLabels.maxOf { measurer.measure(it, labelStyle).size.width }.toDp() } + BarYLabelGap
        }
    }
    val currentOnSelect by rememberUpdatedState(onSelect)
    val palette = BarPalette(
        bars = colors,
        surface = scheme.surface,
        grid = scheme.outlineVariant,
        baseline = scheme.outline,
        average = scheme.onSurface,
        selectedColumn = scheme.surfaceContainerHigh,
        selectedLabel = scheme.onSurface,
    )

    var hovered by remember { mutableStateOf<Int?>(null) }
    var stepped by remember { mutableStateOf<Int?>(null) }
    val selection = if (onSelect != null && !compact) {
        Modifier.indexSelection(groups.size, selectedIndex, groupDescription) {
            stepped = it
            currentOnSelect?.invoke(it)
        }
    } else {
        Modifier
    }
    BoxWithConstraints(modifier.height(height).semantics { this.contentDescription = contentDescription }.then(selection)) {
        val viewport = (maxWidth - labelAreaWidth).coerceAtLeast(0.dp)
        val contentWidth = if (groupWidth == null) viewport else maxOf(viewport, groupWidth * groups.size)
        val scrollable = contentWidth > viewport
        val geometry = with(density) {
            BarGeometry(
                stepPx = if (groups.isEmpty()) 0f else contentWidth.toPx() / groups.size,
                plotTopPx = if (compact) 2.dp.toPx() else BarPlotTop.toPx(),
                plotBottomPx = (if (compact) height - 1.dp else height - BarAxisHeight).toPx(),
                hi = ticks.last(),
            )
        }
        val target = stepped
        if (scrollable && target != null) {
            val viewportPx = with(density) { viewport.toPx() }
            LaunchedEffect(target, geometry, viewportPx) {
                scrollState.reveal(target * geometry.stepPx, (target + 1) * geometry.stepPx, viewportPx)
                stepped = null
            }
        }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.fillMaxSize().then(if (scrollable) Modifier.horizontalScroll(scrollState) else Modifier)) {
                    val tap = if (onSelect == null) {
                        Modifier
                    } else {
                        Modifier.pointerInput(geometry, groups.size) {
                            detectTapGestures { offset ->
                                val index = (offset.x / geometry.stepPx.coerceAtLeast(1f)).toInt()
                                if (index in groups.indices) currentOnSelect?.invoke(index)
                            }
                        }
                    }
                    val hover = if (tooltip == null) {
                        Modifier
                    } else {
                        Modifier.hoverGestures(
                            key = geometry,
                            onMove = { x -> hovered = (x / geometry.stepPx.coerceAtLeast(1f)).toInt().takeIf { it in groups.indices } },
                            onEnd = { hovered = null },
                        )
                    }
                    Canvas(Modifier.width(contentWidth).fillMaxHeight().then(tap).then(hover)) {
                        if (compact) {
                            drawLine(palette.grid, Offset(0f, size.height - 0.5.dp.toPx()), Offset(size.width, size.height - 0.5.dp.toPx()), 1.dp.toPx())
                        } else {
                            ticks.forEach { tick ->
                                val y = geometry.y(tick)
                                val color = if (tick == 0L && groups.any { it.values.size > 1 }) palette.baseline else palette.grid
                                drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                            }
                        }
                        groups.forEachIndexed { i, group -> drawGroup(i, group, selectedIndex, compact, geometry, palette) }
                        if (average != null) {
                            val y = geometry.y(average)
                            drawLine(
                                palette.average,
                                Offset(0f, y),
                                Offset(size.width, y),
                                strokeWidth = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())),
                            )
                        }
                        if (!compact) drawGroupLabels(groups, selectedIndex, geometry, measurer, labelStyle, palette.selectedLabel)
                    }
                }
                val index = hovered?.takeIf { it in groups.indices }
                if (tooltip != null && index != null) {
                    val center = (index + 0.5f) * geometry.stepPx - if (scrollable) scrollState.value else 0
                    ScrubOverlay(center, geometry.y(groups[index].values.maxOrNull() ?: 0L), geometry.plotBottomPx) { tooltip(index) }
                }
            }
            if (!compact) {
                Canvas(Modifier.width(labelAreaWidth).fillMaxHeight()) {
                    drawYLabels(ticks, tickLabels, measurer, labelStyle) { geometry.y(it) }
                }
            }
        }
    }
}

/** Dashed trend line over the bars from the centre of bar [fromIndex] (value [start]) to the last bar ([end]). */
@Immutable
data class TrendLine(val fromIndex: Int, val start: Double, val end: Double)

/**
 * Mini bars of a category by month (trends). Bars with index ≥ [strongFrom] use [strongAlpha], earlier ones
 * [weakAlpha]; heights relative to the maximum of [values], at least 3 dp. The bars spread over the width given by
 * [modifier] (96 dp for six, 120 dp for twelve on the canvas); [color] defaults to `chartExpense`. Decorative: no
 * semantics, the row around it speaks.
 */
@Composable
fun TrendBars(
    values: List<Long>,
    modifier: Modifier = Modifier,
    trend: TrendLine? = null,
    strongFrom: Int = 0,
    strongAlpha: Float = 0.85f,
    weakAlpha: Float = 0.35f,
    barWidth: Dp = 12.dp,
    height: Dp = 36.dp,
    color: Color = Color.Unspecified,
) {
    val barColor = if (color == Color.Unspecified) MonetaTheme.extendedColors.chartExpense else color
    val trendColor = MonetaTheme.colors.onSurface
    Canvas(modifier.height(height)) {
        if (values.isEmpty()) return@Canvas
        val max = maxOf(values.max(), 1L).toDouble()
        val bw = barWidth.toPx()
        val step = if (values.size > 1) (size.width - bw) / (values.size - 1) else 0f
        val usable = size.height - 2.dp.toPx()
        fun y(value: Double) = (size.height - value / max * usable).toFloat()
        values.forEachIndexed { i, value ->
            val h = maxOf(3.dp.toPx(), (value / max * usable).toFloat())
            drawRoundRect(
                barColor,
                topLeft = Offset(i * step, size.height - h),
                size = Size(bw, h),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
                alpha = if (i >= strongFrom) strongAlpha else weakAlpha,
            )
        }
        if (trend != null) {
            drawLine(
                trendColor,
                Offset(trend.fromIndex * step + bw / 2, y(trend.start)),
                Offset((values.size - 1) * step + bw / 2, y(trend.end)),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())),
            )
        }
    }
}

private data class BarGeometry(val stepPx: Float, val plotTopPx: Float, val plotBottomPx: Float, val hi: Long) {
    fun y(value: Long): Float = plotBottomPx - value.toFloat() / hi.coerceAtLeast(1) * (plotBottomPx - plotTopPx)
}

private class BarPalette(
    val bars: List<Color>,
    val surface: Color,
    val grid: Color,
    val baseline: Color,
    val average: Color,
    val selectedColumn: Color,
    val selectedLabel: Color,
)

private fun DrawScope.drawGroup(
    index: Int,
    group: BarGroup,
    selectedIndex: Int?,
    compact: Boolean,
    geometry: BarGeometry,
    palette: BarPalette,
) {
    val count = group.values.size
    if (count == 0) return
    val single = count == 1
    val step = geometry.stepPx
    val gap = if (single) 0f else (if (compact) CompactPairGap else PairGap).toPx()
    val barWidth = when {
        compact && single -> step * 0.6f
        compact -> (step * 0.76f - gap * (count - 1)) / count
        single -> minOf(SingleBarWidth.toPx(), step * 0.8f)
        else -> minOf(PairBarWidth.toPx(), (step * 0.8f - gap * (count - 1)) / count)
    }
    val groupWidth = barWidth * count + gap * (count - 1)
    val left = index * step + (step - groupWidth) / 2
    val selected = index == selectedIndex
    val alpha = when {
        selectedIndex == null || selected -> 1f
        single -> 0.45f
        else -> 0.5f
    }
    if (selected && !single && !compact) {
        val pad = SelectedColumnPadding.toPx()
        drawPath(
            topRoundedPath(left - pad, 0f, groupWidth + pad * 2, geometry.plotBottomPx, Radius.sm.toPx()),
            palette.selectedColumn,
        )
    }
    val radius = when {
        compact -> 1.5.dp.toPx()
        single -> 3.dp.toPx()
        else -> 4.dp.toPx()
    }
    group.values.forEachIndexed { k, value ->
        val color = palette.bars.getOrElse(k) { palette.bars.lastOrNull() ?: Color.Gray }
        val x = left + k * (barWidth + gap)
        val top = geometry.y(value)
        val h = geometry.plotBottomPx - top
        val shape = if (single || compact) {
            Path().apply { addRoundRect(RoundRect(x, top, x + barWidth, top + h, CornerRadius(radius))) }
        } else {
            topRoundedPath(x, top, barWidth, h, radius)
        }
        if (group.partial && k == count - 1) {
            if (single) drawPath(shape, palette.surface)
            val stroke = 1.5.dp.toPx()
            val outline = if (single || compact) {
                Path().apply {
                    addRoundRect(RoundRect(x + stroke / 2, top + stroke / 2, x + barWidth - stroke / 2, top + h, CornerRadius(radius)))
                }
            } else {
                topRoundedPath(x + stroke / 2, top + stroke / 2, barWidth - stroke, h - stroke / 2, radius)
            }
            drawPath(
                outline,
                color,
                alpha = if (single) 1f else alpha,
                style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))),
            )
        } else {
            drawPath(shape, color, alpha = alpha)
        }
    }
}

private fun topRoundedPath(x: Float, y: Float, width: Float, height: Float, radius: Float): Path {
    val r = CornerRadius(minOf(radius, width / 2, height.coerceAtLeast(0f)))
    return Path().apply {
        addRoundRect(RoundRect(x, y, x + width, y + height.coerceAtLeast(0f), r, r, CornerRadius.Zero, CornerRadius.Zero))
    }
}

private fun DrawScope.drawGroupLabels(
    groups: List<BarGroup>,
    selectedIndex: Int?,
    geometry: BarGeometry,
    measurer: TextMeasurer,
    style: TextStyle,
    selectedColor: Color,
) {
    val paired = groups.any { it.values.size > 1 }
    val baseWeight = if (paired) FontWeight.Normal else FontWeight.Medium
    groups.forEachIndexed { i, group ->
        val selected = i == selectedIndex
        val labelStyle = if (selected) style.copy(color = selectedColor, fontWeight = FontWeight.SemiBold) else style.copy(fontWeight = baseWeight)
        val layout = measurer.measure(group.label, labelStyle)
        val center = i * geometry.stepPx + geometry.stepPx / 2
        drawText(layout, topLeft = Offset(center - layout.size.width / 2f, geometry.plotBottomPx + BarLabelGap.toPx()))
    }
}
