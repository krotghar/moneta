package app.moneta.core.designsystem.component

import androidx.compose.ui.Modifier
import app.moneta.core.designsystem.undo.UndoHistory
import kotlinx.coroutines.CompletableDeferred
import androidx.compose.runtime.CompositionLocalProvider
import app.moneta.core.designsystem.table.LocalApplePlatform
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class MtUndoToastTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val history = UndoHistory()

    private fun screen() = TestScreen { MtUndoToast(history, Modifier, millis = 6_000) }

    @Test
    fun `WHEN the message has been shown for its time EXPECT it gone`() {
        // Prepare
        val expected = false

        // Do
        val actual = screen().use {
            history.record("Удалено") {}
            it.frames()
            it.advance(6_000)
            it.has("Удалено")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN undo is pressed as the time runs out EXPECT the undo finished`() {
        // Prepare
        val written = CompletableDeferred<Unit>()
        var finished = false
        val expected = true

        // Do
        screen().use {
            history.record("Удалено") {
                written.await()
                finished = true
            }
            it.frames()
            it.advance(5_000)
            it.click("Вернуть")
            it.advance(2_000)
            written.complete(Unit)
            it.frames()
        }
        val actual = finished

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the message is shown on a Mac and elsewhere EXPECT the key of each`() {
        // Prepare
        val expected = listOf(listOf("Cmd Z"), listOf("Ctrl Z"))

        // Do
        val actual = listOf(true, false).map { apple ->
            TestScreen {
                CompositionLocalProvider(LocalApplePlatform provides apple, LocalTouchInput provides false) { MtUndoToast(history) }
            }.use {
                history.record("Удалено") {}
                it.frames()
                listOf("Cmd Z", "Ctrl Z").filter(it::has)
            }
        }

        // Check
        assertEquals(expected, actual)
    }
}
