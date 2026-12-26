package app.moneta.core.designsystem.component

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals

class MtLeaveQuestionTest {

    private val log = mutableListOf<String>()
    private val guard = MtLeaveGuard()

    private fun screen() = TestScreen {
        CompositionLocalProvider(LocalLeaveGuard provides guard) {
            MtShortcutRoot {
                MtShortcuts { log.add("key").let { true } }
                MtLeaveQuestion(dirty = true) { log += "discarded" }
            }
        }
    }

    @Test
    fun `WHEN a letter is pressed over an editor EXPECT it not heard`() {
        // Prepare
        val expected = emptyList<String>()

        // Do
        screen().use { it.press(Key.N) }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN leaving with typed text and discarding EXPECT the draft dropped before the move`() {
        // Prepare
        val expected = listOf("discarded", "moved")

        // Do
        screen().use {
            guard.leave { log += "moved" }
            it.frames()
            it.click("Не сохранять")
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN leaving with typed text and staying EXPECT no move`() {
        // Prepare
        val expected = emptyList<String>()

        // Do
        screen().use {
            guard.leave { log += "moved" }
            it.frames()
            it.click("Остаться")
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }
}
