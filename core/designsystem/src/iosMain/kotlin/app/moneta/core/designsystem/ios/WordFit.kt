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
        var size = largest.value
        while (size > SMALLEST && performLayout(constraints, text, size.sp).tearsWord()) size -= STEP
        return size.sp
    }

    private companion object {
        const val SMALLEST = 11f
        const val STEP = 1f
    }
}

private fun TextLayoutResult.tearsWord(): Boolean = (0 until lineCount - 1).any { line -> tornAt(layoutInput.text.text, getLineEnd(line)) }

/** Whether a line that ends at [end] cuts what belongs together: a line may end after a space, not a non-breaking one, or a hyphen. */
internal fun tornAt(text: String, end: Int): Boolean = end in 1 until text.length && text[end - 1] !in lineEnds

private const val lineEnds = " \n-\u2013\u2014"
