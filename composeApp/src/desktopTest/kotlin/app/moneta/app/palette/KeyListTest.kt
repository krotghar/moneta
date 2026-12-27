package app.moneta.app.palette

import kotlin.test.Test
import kotlin.test.assertEquals

class KeyListTest {

    @Test
    fun `WHEN the command key is Cmd EXPECT every shortcut with it named so`() {
        // Prepare
        val expected = listOf("Cmd K", "Cmd Z", "/ или Cmd F", "Cmd A", "Cmd Enter")

        // Do
        val actual = keyList("Cmd").map { it.keys }.filter { "Cmd" in it || "Ctrl" in it }

        // Check
        assertEquals(expected, actual)
    }
}
