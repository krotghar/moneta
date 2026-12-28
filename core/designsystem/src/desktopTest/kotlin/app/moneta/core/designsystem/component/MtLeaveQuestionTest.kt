package app.moneta.core.designsystem.component

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class MtLeaveQuestionTest {
    @get:Rule
    val swing = SwingThreadRule()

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

    private class Editor(override var dirty: Boolean = false, override var writing: Boolean = true) : MtGuardedForm {
        override fun save() = Unit

        override fun close() = Unit
    }

    @Test
    fun `WHEN leaving during a write of an unchanged editor EXPECT the move after the write`() {
        // Prepare
        guard.attach(Editor())
        guard.leave { log += "moved" }
        val expected = listOf("closed", "moved")

        // Do
        guard.written { log += "closed" }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN leaving during a write of an unchanged editor EXPECT nothing run and nothing asked`() {
        // Prepare
        guard.attach(Editor())
        val expected = Triple(false, true, emptyList<String>())

        // Do
        guard.leave { log += "moved" }
        val actual = Triple(guard.asking, guard.moveWaiting, log)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN leaving after the write before the editor is gone EXPECT the move at once`() {
        // Prepare
        guard.attach(Editor(dirty = true))
        guard.written {}
        val expected = listOf("moved")

        // Do
        guard.leave { log += "moved" }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }
}
