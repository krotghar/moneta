package app.moneta.core.designsystem.component

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.Test
import kotlin.test.assertEquals

class EarlyKeysTest {

    private fun value(text: String, start: Int, end: Int = start) = TextFieldValue(text, TextRange(start, end))

    @Test
    fun `WHEN an input changes EXPECT the key that was typed`() {
        // Prepare
        val changes = listOf(
            // Over the selected text.
            value("42", 0, 2) to value("4", 1),
            value("2500", 0, 4) to value("+", 1),
            // At the end, with the selection of the input known and not known yet.
            value("4", 1) to value("45", 2),
            value("2500", 0, 4) to value("25005", 5),
            // In the middle.
            value("100", 1) to value("1500", 2),
            value("45", 2) to value("4", 1),
            value("2500", 0, 4) to value("", 0),
            // The focus is lost, the cursor moves.
            value("2500", 0, 4) to value("2500", 4),
        )
        val expected = listOf(
            EarlyKey.Text("4"), EarlyKey.Text("+"), EarlyKey.Text("5"), EarlyKey.Text("5"), EarlyKey.Text("5"),
            EarlyKey.Backspace, EarlyKey.Backspace, null,
        )

        // Do
        val actual = changes.map { (before, after) -> keyBetween(before, after) }

        // Check
        assertEquals(expected, actual)
    }
}
