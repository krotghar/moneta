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

    @Test
    fun `WHEN Backspace is pressed after a character of several code points EXPECT it gone whole`() {
        // Prepare
        val characters = listOf("я", "👍", "👍🏽", "❤️", "👨‍👩‍👧", "🇦🇲", "1️⃣", "й")
        val expected = characters.map { "a" }

        // Do
        val actual = characters.map { value("a$it", 1 + it.length).erased().text }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Backspace is pressed after two flags EXPECT one of them left`() {
        // Prepare
        val expected = value("🇦🇲", 4)

        // Do
        val actual = value("🇦🇲🇷🇺", 8).erased()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the keys of the cursor are pressed EXPECT the selection where a text field puts it`() {
        // Prepare
        fun key(action: EditAction, shift: Boolean = false) = EarlyKey.Edit(action, shift)
        val changes = listOf(
            value("1500", 4) to key(EditAction.Left),
            value("1500", 0, 4) to key(EditAction.Left),
            value("1500", 0, 4) to key(EditAction.Right),
            value("1500", 4) to key(EditAction.Left, shift = true),
            value("1500", 2) to key(EditAction.Home),
            value("1500", 2) to key(EditAction.End, shift = true),
            value("1500", 1) to key(EditAction.Delete),
            value("1500", 1, 3) to key(EditAction.Delete),
            value("1500", 4) to key(EditAction.Delete),
            value("1500", 4) to key(EditAction.SelectAll),
            value("a👍🏽", 5) to key(EditAction.Left),
        )
        val expected = listOf(
            value("1500", 3), value("1500", 0), value("1500", 4), value("1500", 4, 3), value("1500", 0), value("1500", 2, 4),
            value("100", 1), value("10", 1), value("1500", 4), value("1500", 0, 4), value("a👍🏽", 1),
        )

        // Do
        val actual = changes.map { (before, key) -> before.edited(key) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the cursor moves in an input that has not got the last keys EXPECT it moved in the text shown`() {
        // Prepare
        // «15» is composed, «156» is shown.
        val shown = value("156", 3)
        val composed = value("15", 2)
        val moves = listOf(value("15", 1), value("15", 0), value("15", 0, 2), value("15", 2))
        val expected = listOf(value("156", 1), value("156", 0), value("156", 0, 3), shown)

        // Do
        val actual = moves.map { changeOf(shown, composed, it) }

        // Check
        assertEquals(expected, actual)
    }
}
