package app.moneta.core.designsystem.ios

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.sp

/** Below this a text is not made smaller: a word longer than the line breaks after all. */
private const val SMALLEST = 17f

/**
 * A text that wraps between words only: with the largest sizes a long word is wider than its line, and Compose tears it
 * wherever the line ends. The whole text gets smaller until its longest word fits.
 */
@Composable
fun WordsText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    if (!IosTheme.type.large) {
        IosText(text, style, color, modifier, maxLines)
        return
    }
    val measurer = rememberTextMeasurer()
    val fit = remember(measurer, style) { WordsFit(measurer, style) }
    BasicText(text, modifier, style.copy(color = color, lineHeight = LINE.em()), maxLines = maxLines, autoSize = fit)
}

private const val LINE = 1.2f

private fun Float.em(): TextUnit = TextUnit(this, TextUnitType.Em)

private class WordsFit(private val measurer: TextMeasurer, private val style: TextStyle) : TextAutoSize {
    private val size = style.fontSize.value

    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        if (!constraints.hasBoundedWidth) return size.sp
        // Not `performLayout`: it lays out the whole text whatever it is given. A no-break space does not end a word.
        val width = text.text.split(' ', '\n').maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
        if (width <= constraints.maxWidth) return size.sp
        return (size * constraints.maxWidth / width - ROUNDING).coerceIn(minOf(SMALLEST, size), size).sp
    }

    override fun equals(other: Any?) = other is WordsFit && other.measurer == measurer && other.style == style

    override fun hashCode() = style.hashCode()

    private companion object {
        /** Advances of the glyphs are rounded: the exact share may still be a pixel too wide. */
        const val ROUNDING = 0.3f
    }
}
