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

    private val gate = ActionKeyGate()

    private fun down(key: Key, char: Char? = null, withModifier: Boolean = false) =
        KeyPress(key, char?.code ?: NO_CHAR, down = true, withModifier = withModifier)

    private fun up(key: Key) = KeyPress(key, NO_CHAR, down = false)

    private fun keypad(
        vararg presses: KeyPress,
        done: (() -> Unit)? = onDone,
        dismiss: (() -> Unit)? = onDismiss,
    ): Pair<List<Boolean>, List<Any>> =
        presses.map { handleKeypadKey(it, gate, onKey, done, onClear, dismiss) } to calls.toList()

    private fun calc(vararg presses: KeyPress, dismiss: (() -> Unit)? = onDismiss): Pair<List<Boolean>, List<Any>> =
        presses.map { handleCalcKey(it, gate, onCalcKey, dismiss) } to calls.toList()

    @Test
    fun `WHEN a digit is typed on the keypad EXPECT that digit taken`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(KeypadKey.Digit(7))

        // Do
        val actual = keypad(down(Key.Seven, '7'))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a dot is typed on the keypad EXPECT the comma`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(KeypadKey.Comma)

        // Do
        val actual = keypad(down(Key.Period, '.'))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN minus is typed on the keypad EXPECT the minus key`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(KeypadKey.Minus)

        // Do
        val actual = keypad(down(Key.Minus, '-'))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backspace is pressed on the keypad EXPECT the backspace key`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(KeypadKey.Backspace)

        // Do
        val actual = keypad(down(Key.Backspace))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter is pressed and released on the keypad EXPECT done`() {
        // Prepare
        val expected = listOf(true, true) to listOf<Any>("done")

        // Do
        val actual = keypad(down(Key.Enter, '\n'), up(Key.Enter))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter is pressed and the screen has no done EXPECT the key left to others`() {
        // Prepare
        val expected = listOf(false) to emptyList<Any>()

        // Do
        val actual = keypad(down(Key.Enter, '\n'), done = null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN delete is pressed and released on the keypad EXPECT clear`() {
        // Prepare
        val expected = listOf(true, true) to listOf<Any>("clear")

        // Do
        val actual = keypad(down(Key.Delete), up(Key.Delete))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN escape is pressed and released on the keypad EXPECT dismiss`() {
        // Prepare
        val expected = listOf(true, true) to listOf<Any>("dismiss")

        // Do
        val actual = keypad(down(Key.Escape), up(Key.Escape))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a letter is typed on the keypad EXPECT the key left to others`() {
        // Prepare
        val expected = listOf(false) to emptyList<Any>()

        // Do
        val actual = keypad(down(Key.A, 'a'))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a star is typed on the calculator EXPECT times`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(CalcKey.Times)

        // Do
        val actual = calc(down(Key.Multiply, '*'))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a slash is typed on the calculator EXPECT divide`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(CalcKey.Divide)

        // Do
        val actual = calc(down(Key.Slash, '/'))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter is pressed on the calculator EXPECT equals`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(CalcKey.Equals)

        // Do
        val actual = calc(down(Key.Enter))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN delete is pressed on the calculator EXPECT clear`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(CalcKey.Clear)

        // Do
        val actual = calc(down(Key.Delete))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN escape is pressed and released on the calculator EXPECT dismiss`() {
        // Prepare
        val expected = listOf(true, true) to listOf<Any>("dismiss")

        // Do
        val actual = calc(down(Key.Escape), up(Key.Escape))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit is typed on the calculator EXPECT that digit taken`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(CalcKey.Digit(0))

        // Do
        val actual = calc(down(Key.Zero, '0'))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the numpad star comes without a character EXPECT times`() {
        // Prepare
        val expected = listOf(true) to listOf<Any>(CalcKey.Times)

        // Do
        val actual = calc(down(Key.NumPadMultiply))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter is held on the keypad EXPECT done not called before release`() {
        // Prepare
        val expected = listOf(true, true, true) to emptyList<Any>()

        // Do
        val actual = keypad(down(Key.Enter, '\n'), down(Key.Enter, '\n'), down(Key.Enter, '\n'))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter is held and released on the keypad EXPECT done once`() {
        // Prepare
        val expected = listOf(true, true, true) to listOf<Any>("done")

        // Do
        val actual = keypad(down(Key.Enter, '\n'), down(Key.Enter, '\n'), up(Key.Enter))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter is released without its press on the keypad EXPECT the key left to others`() {
        // Prepare
        val expected = listOf(false) to emptyList<Any>()

        // Do
        val actual = keypad(up(Key.Enter))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN enter comes with a modifier on the keypad EXPECT the key left to the system`() {
        // Prepare
        val expected = listOf(false, false) to emptyList<Any>()

        // Do
        val actual = keypad(down(Key.Enter, '\n', withModifier = true), up(Key.Enter).copy(withModifier = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit comes with a modifier on the keypad EXPECT the key left to the system`() {
        // Prepare
        val expected = listOf(false) to emptyList<Any>()

        // Do
        val actual = keypad(down(Key.One, '1', withModifier = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a digit is released on the keypad EXPECT nothing typed again`() {
        // Prepare
        val expected = listOf(true, false) to listOf<Any>(KeypadKey.Digit(1))

        // Do
        val actual = keypad(down(Key.One, '1'), up(Key.One))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a star comes with a modifier on the calculator EXPECT the key left to the system`() {
        // Prepare
        val expected = listOf(false) to emptyList<Any>()

        // Do
        val actual = calc(down(Key.Multiply, '*', withModifier = true))

        // Check
        assertEquals(expected, actual)
    }
}
