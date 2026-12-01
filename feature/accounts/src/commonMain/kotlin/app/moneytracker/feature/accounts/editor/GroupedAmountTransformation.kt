package app.moneytracker.feature.accounts.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import app.moneytracker.core.designsystem.format.INPUT_THOUSANDS_SEPARATOR
import app.moneytracker.core.designsystem.format.groupThousands

private val amountPattern = Regex("""-?\d*([.,]\d*)?""")

/** Shows the integer part of a typed amount grouped by thousands; the raw text of the field is not changed. */
internal object GroupedAmountTransformation : VisualTransformation {

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (!amountPattern.matches(raw)) return TransformedText(text, OffsetMapping.Identity)
        val start = if (raw.startsWith('-')) 1 else 0
        val end = raw.indexOfFirst { it == ',' || it == '.' }.let { if (it < 0) raw.length else it }
        val grouped = groupThousands(raw.substring(start, end), INPUT_THOUSANDS_SEPARATOR)
        val shown = raw.substring(0, start) + grouped + raw.substring(end)
        // transformedOf[i] is the position in the shown text of the original offset i.
        val transformedOf = IntArray(raw.length + 1) { it }
        var position = start
        for (i in start until end) {
            while (!grouped[position - start].isDigit()) position++
            transformedOf[i] = position
            position++
        }
        for (i in end..raw.length) transformedOf[i] = i + position - end
        return TransformedText(AnnotatedString(shown), Mapping(transformedOf))
    }

    private class Mapping(val transformedOf: IntArray) : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int = transformedOf[offset.coerceIn(0, transformedOf.lastIndex)]

        override fun transformedToOriginal(offset: Int): Int =
            transformedOf.indexOfFirst { it >= offset }.let { if (it < 0) transformedOf.lastIndex else it }
    }
}
