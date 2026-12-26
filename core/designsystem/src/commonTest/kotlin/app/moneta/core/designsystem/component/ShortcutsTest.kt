package app.moneta.core.designsystem.component

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals

class ShortcutsTest {

    private val log = mutableListOf<String>()
    private val registry = ShortcutRegistry()

    private fun press(
        key: Key,
        char: Char = 0.toChar(),
        down: Boolean = true,
        command: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
    ) = shortcutOf(key, char.code, down, command, alt, shift)

    private fun taking(name: String, takes: Boolean = true): (MtShortcut) -> Boolean = {
        log += name
        takes
    }

    @Test
    fun `WHEN a key is pressed with Ctrl and Shift EXPECT both in the shortcut`() {
        // Prepare
        val expected = MtShortcut(Key.Z, command = true, shift = true)

        // Do
        val actual = press(Key.Z, 'z', command = true, shift = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN released, with Alt, Esc or a modifier alone EXPECT no shortcut`() {
        // Prepare
        val expected = listOf<MtShortcut?>(null, null, null, null)

        // Do
        val actual = listOf(
            press(Key.N, down = false),
            press(Key.N, alt = true),
            press(Key.Escape),
            press(Key.ShiftLeft, shift = true),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the number pad is used EXPECT the main keys`() {
        // Prepare
        val expected = listOf(MtShortcut(Key.Five), MtShortcut(Key.Enter))

        // Do
        val actual = listOf(press(Key.NumPad5, '5'), press(Key.NumPadEnter))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the physical key is known in a Russian layout EXPECT it kept`() {
        // Prepare
        val expected = MtShortcut(Key.N)

        // Do
        val actual = press(Key.N, 'т')

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a Cyrillic letter tells the key EXPECT the QWERTY key of its place`() {
        // Prepare
        val expected = listOf(Key.Q, Key.P, Key.A, Key.L, Key.Z, Key.N, Key.M, Key.C)

        // Do
        val actual = "йзфдятьС".map { press(Key.Unknown, it)?.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two handlers take a key EXPECT only the one connected last asked`() {
        // Prepare
        registry.connect(taking("shell"))
        registry.connect(taking("section"))
        val expected = listOf("section")

        // Do
        registry.dispatch(MtShortcut(Key.N), formOpen = false)
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last handler passes EXPECT the earlier one asked`() {
        // Prepare
        registry.connect(taking("shell"))
        registry.connect(taking("section", takes = false))
        val expected = listOf("section", "shell")

        // Do
        registry.dispatch(MtShortcut(Key.N), formOpen = false)
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a handler is disconnected EXPECT the key not taken`() {
        // Prepare
        val handler = taking("shell")
        registry.connect(handler)
        registry.disconnect(handler)
        val expected = false

        // Do
        val actual = registry.dispatch(MtShortcut(Key.N), formOpen = false)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text field is open EXPECT only commands the field does not need`() {
        // Prepare
        registry.inputStarted()
        registry.connect { true }
        val shortcuts = listOf(
            MtShortcut(Key.N), MtShortcut(Key.One), MtShortcut(Key.Enter), MtShortcut(Key.Delete),
            MtShortcut(Key.Z, command = true), MtShortcut(Key.A, command = true), MtShortcut(Key.K, command = true),
        )
        val expected = listOf(false, false, false, false, false, false, true)

        // Do
        val actual = shortcuts.map { registry.dispatch(it, formOpen = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an editor is open EXPECT letters and digits silent and the rest heard`() {
        // Prepare
        registry.connect { true }
        val shortcuts = listOf(
            MtShortcut(Key.N), MtShortcut(Key.N, shift = true), MtShortcut(Key.Five),
            MtShortcut(Key.Enter), MtShortcut(Key.Z, command = true),
        )
        val expected = listOf(false, false, false, true, true)

        // Do
        val actual = shortcuts.map { registry.dispatch(it, formOpen = true) }

        // Check
        assertEquals(expected, actual)
    }
}
