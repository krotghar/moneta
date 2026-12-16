package app.moneta.core.designsystem.component

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals

private const val NO_CHAR = 0

class KeypadKeysTest {

    private val calls = mutableListOf<Any>()
    private val onKey: (KeypadKey) -> Unit = { calls += it }
    private val onCalcKey: (CalcKey) -> Unit = { calls += it }
    private val onDone = { calls += "done"; Unit }
    private val onClear = { calls += "clear"; Unit }
    private val onDismiss = { calls += "dismiss"; Unit }

    private fun keypad(key: Key, char: Char?, done: (() -> Unit)? = onDone, dismiss: (() -> Unit)? = onDismiss): Pair<Boolean, List<Any>> =
        handleKeypadKey(key, char?.code ?: NO_CHAR, onKey, done, onClear, dismiss) to calls.toList()

    private fun calc(key: Key, char: Char?, dismiss: (() -> Unit)? = onDismiss): Pair<Boolean, List<Any>> =
        handleCalcKey(key, char?.code ?: NO_CHAR, onCalcKey, dismiss) to calls.toList()

    @Test
    fun `WHEN a digit is typed on the keypad EXPECT that digit taken`() {
        // Prepare
        val expected = true to listOf<Any>(KeypadKey.Digit(7))

        // Do
        val actual = keypad(Key.Seven, '7')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dot is typed on the keypad EXPECT the comma`() {
        // Prepare
        val expected = true to listOf<Any>(KeypadKey.Comma)

        // Do
        val actual = keypad(Key.Period, '.')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN minus is typed on the keypad EXPECT the minus key`() {
        // Prepare
        val expected = true to listOf<Any>(KeypadKey.Minus)

        // Do
        val actual = keypad(Key.Minus, '-')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace is pressed on the keypad EXPECT the backspace key`() {
        // Prepare
        val expected = true to listOf<Any>(KeypadKey.Backspace)

        // Do
        val actual = keypad(Key.Backspace, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter is pressed on the keypad EXPECT done`() {
        // Prepare
        val expected = true to listOf<Any>("done")

        // Do
        val actual = keypad(Key.Enter, '\n')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter is pressed and the screen has no done EXPECT the key left to others`() {
        // Prepare
        val expected = false to emptyList<Any>()

        // Do
        val actual = keypad(Key.Enter, '\n', done = null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN delete is pressed on the keypad EXPECT clear`() {
        // Prepare
        val expected = true to listOf<Any>("clear")

        // Do
        val actual = keypad(Key.Delete, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN escape is pressed on the keypad EXPECT dismiss`() {
        // Prepare
        val expected = true to listOf<Any>("dismiss")

        // Do
        val actual = keypad(Key.Escape, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a letter is typed on the keypad EXPECT the key left to others`() {
        // Prepare
        val expected = false to emptyList<Any>()

        // Do
        val actual = keypad(Key.A, 'a')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a star is typed on the calculator EXPECT times`() {
        // Prepare
        val expected = true to listOf<Any>(CalcKey.Times)

        // Do
        val actual = calc(Key.Multiply, '*')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a slash is typed on the calculator EXPECT divide`() {
        // Prepare
        val expected = true to listOf<Any>(CalcKey.Divide)

        // Do
        val actual = calc(Key.Slash, '/')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter is pressed on the calculator EXPECT equals`() {
        // Prepare
        val expected = true to listOf<Any>(CalcKey.Equals)

        // Do
        val actual = calc(Key.Enter, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN delete is pressed on the calculator EXPECT clear`() {
        // Prepare
        val expected = true to listOf<Any>(CalcKey.Clear)

        // Do
        val actual = calc(Key.Delete, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN escape is pressed on the calculator EXPECT dismiss`() {
        // Prepare
        val expected = true to listOf<Any>("dismiss")

        // Do
        val actual = calc(Key.Escape, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit is typed on the calculator EXPECT that digit taken`() {
        // Prepare
        val expected = true to listOf<Any>(CalcKey.Digit(0))

        // Do
        val actual = calc(Key.Zero, '0')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the numpad star comes without a character EXPECT times`() {
        // Prepare
        val expected = true to listOf<Any>(CalcKey.Times)

        // Do
        val actual = calc(Key.NumPadMultiply, null)

        // Check
        assertEquals(expected, actual)
    }
}
