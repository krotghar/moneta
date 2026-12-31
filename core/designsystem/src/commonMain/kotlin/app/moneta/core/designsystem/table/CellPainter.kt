package app.moneta.core.designsystem.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.resources.Res
import app.moneta.core.designsystem.resources.material_symbols_rounded
import app.moneta.core.designsystem.theme.CATEGORY_CIRCLE_ALPHA
import app.moneta.core.designsystem.theme.DRAM_SIGN
import app.moneta.core.designsystem.theme.LocalFontFamilies
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.currencyGlyphText
import kotlin.math.max
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.Font

private const val LAYOUT_LIMIT = 2_000
private const val UNBOUNDED = 100_000
private const val LIGATURE_WIDTH_LIMIT = 1.5f

internal enum class CellStyle { Text, Strong, Number, StrongNumber, Small, Under }

/** The table text: cells draw it and the field in a cell types it. */
@Composable
internal fun cellTextStyle(): TextStyle = MonetaTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.5.sp)

/**
 * Draws the cells without composition. Text layouts are shared by (text, style, width): names of payees and categories
 * repeat, so most rows measure nothing.
 */
internal class CellPainter(
    private val measurer: TextMeasurer,
    private val density: Density,
    private val styles: Map<CellStyle, TextStyle>,
    private val armenian: FontFamily,
    private val icons: FontFamily,
    val content: Color,
    val muted: Color,
    val error: Color,
    private val highlightColor: Color,
    val outline: Color,
) {
    private data class Key(val text: String, val style: CellStyle?, val width: Int, val size: Float)

    private val layouts = BoundedCache<Key, TextLayoutResult>(LAYOUT_LIMIT)
    private val scope = MtCellScope(this, density)

    fun layout(text: String, style: CellStyle, width: Int = UNBOUNDED): TextLayoutResult =
        layouts.getOrPut(Key(text, style, width, 0f)) {
            measurer.measure(
                currencyGlyphText(text, armenian),
                styles.getValue(style),
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
                maxLines = 1,
                constraints = Constraints(maxWidth = width.coerceAtLeast(0)),
            )
        }

    private fun glyph(name: String, sizePx: Float): TextLayoutResult =
        layouts.getOrPut(Key(name, null, UNBOUNDED, sizePx)) {
            val style = TextStyle(fontFamily = icons, fontSize = with(density) { sizePx.toSp() })
            val measured = measurer.measure(name, style, softWrap = false, maxLines = 1)
            // A name the font has no ligature for is drawn as letters, much wider than a glyph.
            if (measured.size.width > sizePx * LIGATURE_WIDTH_LIMIT) {
                measurer.measure("category", style, softWrap = false, maxLines = 1)
            } else {
                measured
            }
        }

    /** A glyph in the square of [sizePx] at [topLeft]. */
    fun icon(draw: DrawScope, name: String, topLeft: Offset, sizePx: Float, color: Color) {
        val layout = glyph(name, sizePx)
        draw.drawText(layout, color, Offset(topLeft.x + (sizePx - layout.size.width) / 2, topLeft.y + sizePx - layout.firstBaseline))
    }

    /** One scope for all cells: drawing is single-threaded and nothing keeps it. */
    fun cell(draw: DrawScope, slot: ColumnSlot, end: Boolean, strong: Boolean): MtCellScope = scope.also {
        it.begin(draw, slot.x, slot.width, end, strong)
    }

    fun highlight(draw: DrawScope, layout: TextLayoutResult, at: Offset, start: Int, length: Int) = with(draw) {
        val visible = if (layout.isLineEllipsized(0)) layout.getLineEnd(0, visibleEnd = true) else layout.layoutInput.text.length
        val last = minOf(start + length, visible) - 1
        if (start > last) return@with
        val left = layout.getBoundingBox(start).left
        val right = layout.getBoundingBox(last).right
        drawRoundRect(highlightColor, at + Offset(left, 0f), Size(right - left, layout.size.height.toFloat()), CornerRadius(2.dp.toPx()))
    }
}

/**
 * Drawing inside one cell. The parts go from left to right, in an `end` column from right to left; text is cut with an
 * ellipsis at the edge of the cell.
 */
class MtCellScope internal constructor(
    private val painter: CellPainter,
    private val base: Density,
) : Density {
    private var draw: DrawScope? = null
    private var x = 0f
    private var width = 0f
    private var used = 0f
    private var end = false
    private var strong = false

    override val density: Float get() = base.density
    override val fontScale: Float get() = base.fontScale

    val content: Color get() = painter.content
    val muted: Color get() = painter.muted
    val error: Color get() = painter.error

    internal fun begin(draw: DrawScope, x: Float, width: Float, end: Boolean, strong: Boolean) {
        this.draw = draw
        this.x = x
        this.width = width
        this.end = end
        this.strong = strong
        used = 0f
    }

    private val gap: Float get() = 7.dp.toPx()

    private val room: Float get() = width - used

    /** Takes [size] of the cell and returns the left edge of the part. */
    private fun take(size: Float): Float {
        val left = if (end) x + width - used - size else x + used
        used += size + gap
        return left
    }

    private val textStyle: CellStyle
        get() = when {
            end -> if (strong) CellStyle.StrongNumber else CellStyle.Number
            else -> if (strong) CellStyle.Strong else CellStyle.Text
        }

    /** [keep] — room left free for what follows, normally [tagWidth]; [highlight] — a found substring. */
    fun text(text: String, color: Color = content, keep: Dp = 0.dp, highlight: String = "") {
        val draw = draw ?: return
        val available = room - keep.toPx()
        if (text.isEmpty() || available < 1f) return
        val style = textStyle
        // ֏ is set in another font and would move the baseline of the whole line: the last one is drawn on its own.
        val dram = if (text.length > 1 && text.last() == DRAM_SIGN) painter.layout(DRAM_SIGN.toString(), style) else null
        val head = if (dram == null) text else text.dropLast(1)
        val headRoom = (available - (dram?.size?.width ?: 0)).toInt().coerceAtLeast(0)
        val layout = painter.layout(head, style, headRoom)
        val headWidth = if (dram == null || layout.isLineEllipsized(0)) {
            layout.size.width.toFloat()
        } else {
            // With the space before the sign, which the width of the line leaves out.
            max(layout.size.width.toFloat(), layout.getHorizontalPosition(head.length, usePrimaryDirection = true))
        }
        val left = take(headWidth + (dram?.size?.width ?: 0))
        val top = ((draw.size.height - layout.size.height) / 2).roundToInt().toFloat()
        val at = Offset(left, top)
        if (highlight.isNotEmpty()) {
            val start = head.indexOf(highlight, ignoreCase = true)
            if (start >= 0) painter.highlight(draw, layout, at, start, highlight.length)
        }
        draw.drawText(layout, color, at)
        if (dram != null) {
            draw.drawText(dram, color, Offset(left + headWidth, top + layout.firstBaseline - dram.firstBaseline))
        }
    }

    /** Two lines that fit the height of a row, the second one smaller; in an `end` column both stand at the right. */
    fun lines(top: String, bottom: String, color: Color = content, bottomColor: Color = muted, highlight: String = "") {
        val draw = draw ?: return
        if (room < 1f) return
        val first = painter.layout(top, textStyle, room.toInt())
        val second = painter.layout(bottom, CellStyle.Under, room.toInt())
        val width = max(first.size.width, second.size.width)
        val left = take(width.toFloat())
        val y = ((draw.size.height - first.size.height - second.size.height) / 2).roundToInt().toFloat()
        fun x(layout: TextLayoutResult) = if (end) left + width - layout.size.width else left
        val at = Offset(x(first), y)
        if (highlight.isNotEmpty()) {
            val start = top.indexOf(highlight, ignoreCase = true)
            if (start >= 0) painter.highlight(draw, first, at, start, highlight.length)
        }
        draw.drawText(first, color, at)
        draw.drawText(second, bottomColor, Offset(x(second), y + first.size.height))
    }

    fun icon(name: String, color: Color = muted, size: Dp = 18.dp) {
        val draw = draw ?: return
        val px = size.toPx()
        if (room < px) return
        painter.icon(draw, name, Offset(take(px), (draw.size.height - px) / 2), px, color)
    }

    /**
     * The category circle of [color] with its icon; [dashed] — planned: an outline and an icon of [color], no fill.
     * [circle] — the fill of a sign that is not of a category, the icon then being of [color] over it.
     */
    fun avatar(icon: String, color: Color, dashed: Boolean = false, circle: Color = color.copy(alpha = CATEGORY_CIRCLE_ALPHA)) {
        val draw = draw ?: return
        val size = 22.dp.toPx()
        if (room < size) return
        val left = take(size)
        val center = Offset(left + size / 2, draw.size.height / 2)
        if (dashed) {
            val stroke = 1.dp.toPx()
            val dashes = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
            draw.drawCircle(color, (size - stroke) / 2, center, style = Stroke(stroke, pathEffect = dashes))
        } else {
            draw.drawCircle(circle, size / 2, center)
        }
        val glyph = 14.dp.toPx()
        painter.icon(draw, icon, Offset(center.x - glyph / 2, center.y - glyph / 2), glyph, color)
    }

    /**
     * A filled capsule 22 high with [text] in the number style of the cell, 9 dp inside at both sides. With no room for
     * it, [text] alone in [contentColor], which therefore has to read on the row as well.
     */
    fun pill(text: String, container: Color, contentColor: Color) {
        val draw = draw ?: return
        val layout = painter.layout(text, CellStyle.StrongNumber)
        val pill = layout.size.width + 18.dp.toPx()
        if (room < pill) return text(text, contentColor)
        val left = take(pill)
        val height = 22.dp.toPx()
        draw.drawRoundRect(container, Offset(left, (draw.size.height - height) / 2), Size(pill, height), CornerRadius(height / 2))
        val top = ((draw.size.height - layout.size.height) / 2).roundToInt().toFloat()
        draw.drawText(layout, contentColor, Offset(left + 9.dp.toPx(), top))
    }

    /** Takes [width] of the cell, like any other part; [paint] gets its bounds, the full height of the row. Empty — an indent. */
    fun part(width: Dp, paint: DrawScope.(Rect) -> Unit = {}) {
        val draw = draw ?: return
        val px = width.toPx()
        if (room < px) return
        val left = take(px)
        draw.paint(Rect(left, 0f, left + px, draw.size.height))
    }

    private fun chipWidth(text: String, icon: String?): Float =
        painter.layout(text, CellStyle.Small).size.width + 10.dp.toPx() + if (icon == null) 0f else 16.dp.toPx()

    /** The room [tag] takes, for `text(keep = …)`. */
    fun tagWidth(text: String, icon: String? = null): Dp = (chipWidth(text, icon) + gap).toDp()

    fun tag(text: String, color: Color = muted, icon: String? = null) {
        val draw = draw ?: return
        val chip = chipWidth(text, icon)
        if (room < chip) return
        val left = take(chip)
        val height = 18.dp.toPx()
        val top = (draw.size.height - height) / 2
        draw.drawRoundRect(color, Offset(left, top), Size(chip, height), CornerRadius(4.dp.toPx()), Stroke(1.dp.toPx()))
        var textLeft = left + 5.dp.toPx()
        if (icon != null) {
            val glyph = 13.dp.toPx()
            painter.icon(draw, icon, Offset(textLeft, (draw.size.height - glyph) / 2), glyph, color)
            textLeft += 16.dp.toPx()
        }
        val layout = painter.layout(text, CellStyle.Small)
        draw.drawText(layout, color, Offset(textLeft, (draw.size.height - layout.size.height) / 2))
    }
}

/** A new painter, with an empty cache, for another width, theme, density or set of fonts. */
@Composable
internal fun rememberCellPainter(width: Int): CellPainter {
    val measurer = rememberTextMeasurer(0)
    val density = LocalDensity.current
    val colors = MonetaTheme.colors
    val highlight = MonetaTheme.extendedColors.searchHighlight
    val text = cellTextStyle()
    val small = MonetaTheme.typography.bodySmall
    val armenian = LocalFontFamilies.current.armenian
    val symbols = Font(Res.font.material_symbols_rounded)
    val icons = remember(symbols) { FontFamily(symbols) }
    return remember(width, measurer, density, colors, highlight, text, small, armenian, icons) {
        val strong = text.copy(fontWeight = FontWeight.SemiBold)
        CellPainter(
            measurer,
            density,
            mapOf(
                CellStyle.Text to text,
                CellStyle.Strong to strong,
                CellStyle.Number to text.copy(fontFeatureSettings = "tnum"),
                CellStyle.StrongNumber to strong.copy(fontFeatureSettings = "tnum"),
                CellStyle.Small to small,
                CellStyle.Under to small.copy(fontSize = 12.sp, lineHeight = 14.sp, fontFeatureSettings = "tnum"),
            ),
            armenian, icons, colors.onSurface, colors.onSurfaceVariant, colors.error, highlight, colors.outline,
        )
    }
}
