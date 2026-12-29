package app.moneta.core.designsystem.ios

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Makes the text smaller than [largest] only when a word would otherwise be torn between two lines. */
internal data class WordFit(private val largest: TextUnit) : TextAutoSize {

    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        fun fits(size: Int) = !performLayout(constraints, text, size.sp).tearsWord()
        if (!performLayout(constraints, text, largest).tearsWord()) return largest
        var low = if (largest.value > READABLE) READABLE else SMALLEST
        // A link longer than the line: smaller letters would not help it.
        if (!fits(low)) return largest
        var high = largest.value.toInt()
        while (high - low > 1) {
            val middle = (low + high) / 2
            if (fits(middle)) low = middle else high = middle
        }
        return low.sp
    }

    private companion object {
        /** A large text is not made smaller than the usual one. */
        const val READABLE = 17
        const val SMALLEST = 11
    }
}

private fun TextLayoutResult.tearsWord(): Boolean = (0 until lineCount - 1).any { line -> tornAt(layoutInput.text.text, getLineEnd(line)) }

/** «27-го» stays in one line. */
fun wholeOrdinals(text: String): String = text.replace("-го", "\u2011го")

/** Whether a line that ends at [end] cuts what belongs together: a line may end after a space, not a non-breaking one, a hyphen or a slash. */
internal fun tornAt(text: String, end: Int): Boolean = end in 1 until text.length && text[end - 1] !in lineEnds

private const val lineEnds = " \n/-\u2013\u2014"
