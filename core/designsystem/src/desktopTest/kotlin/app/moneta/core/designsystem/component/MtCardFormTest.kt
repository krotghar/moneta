package app.moneta.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class MtCardFormTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val log = mutableListOf<String>()
    private val form = MtFormState()
    private val guard = MtLeaveGuard()
    private var dirty by mutableStateOf(true)
    private var open by mutableStateOf(true)
    private val focused = mutableListOf<String>()

    private fun screen(shell: MtLeaveGuard? = guard, multiline: Boolean = false) = TestScreen {
        CompositionLocalProvider(LocalLeaveGuard provides shell) { Form(multiline) }
    }

    @Composable
    private fun Form(multiline: Boolean) {
        Box(Modifier.size(340.dp, 600.dp)) {
            if (!open) return@Box
            MtCardForm(
                title = "Счёт",
                dirty = dirty,
                onSave = { log += "save" },
                onClose = {
                    log += "close"
                    open = false
                },
                state = form,
            ) {
                BasicTextField("", {}, Modifier.formField(form, "name", first = true).onFocusChanged { if (it.isFocused) focused += "name" }, singleLine = !multiline)
                BasicTextField("", {}, Modifier.formField(form, "rate").onFocusChanged { if (it.isFocused) focused += "rate" })
            }
        }
    }

    /** The question of a move asked while the form has typed text. */
    private fun TestScreen.leave() {
        guard.leave { log += "moved" }
        frames()
    }

    private fun answerByEnterOn(button: String): List<String> {
        screen().use {
            it.leave()
            it.focus(button)
            it.press(Key.Enter)
        }
        return log
    }

    @Test
    fun `WHEN Enter is pressed in a one line field EXPECT a save`() {
        // Prepare
        val expected = listOf("save")

        // Do
        screen().use { it.press(Key.Enter) }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed in a multiline field EXPECT no save`() {
        // Prepare
        val expected = emptyList<String>()

        // Do
        screen(multiline = true).use { it.press(Key.Enter) }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl Enter is pressed in a multiline field EXPECT a save`() {
        // Prepare
        val expected = listOf("save")

        // Do
        screen(multiline = true).use { it.press(Key.Enter, command = true) }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed on the question itself EXPECT a save`() {
        // Prepare
        val expected = listOf("save")

        // Do
        screen().use {
            it.leave()
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed on Discard of the question EXPECT closed and moved without a save`() {
        // Prepare
        val expected = listOf("close", "moved")

        // Do
        val actual = answerByEnterOn("Не сохранять")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed on Save of the question EXPECT a save`() {
        // Prepare
        val expected = listOf("save")

        // Do
        val actual = answerByEnterOn("Сохранить")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed on Stay of the question EXPECT nothing saved and nothing asked`() {
        // Prepare
        val expected = emptyList<String>() to false

        // Do
        val actual = answerByEnterOn("Остаться").toList() to guard.asking

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed on Cancel EXPECT the form closed without a save`() {
        // Prepare
        val expected = listOf("close")

        // Do
        screen().use {
            it.focus("Отмена")
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the save of the question is confirmed EXPECT the form closed and the move made`() {
        // Prepare
        val expected = listOf("save", "close", "moved")

        // Do
        screen().use {
            it.leave()
            it.click("Сохранить")
            form.saved { log += "shown" }
            it.frames()
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same form is changed again after a save EXPECT it to save again`() {
        // Prepare
        val expected = listOf("save", "shown", "save")

        // Do
        screen().use {
            it.click("Сохранить")
            form.saved { log += "shown" }
            it.frames()
            it.click("Сохранить")
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed on an unchanged form EXPECT it closed`() {
        // Prepare
        dirty = false
        val expected = listOf("close")

        // Do
        screen().use { it.press(Key.Escape) }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed on a changed form EXPECT the question and the form open`() {
        // Prepare
        val expected = true to emptyList<String>()

        // Do
        val asked = screen().use {
            it.press(Key.Escape)
            it.has("Есть несохранённые правки")
        }
        val actual = asked to log.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed on the question EXPECT the cursor back in the field left`() {
        // Prepare
        val expected = listOf("rate")

        // Do
        screen().use {
            form.fields.getValue("rate").focus.requestFocus()
            it.frames()
            it.press(Key.Escape)
            focused.clear()
            it.press(Key.Escape)
        }
        val actual = focused

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a save fails on a field EXPECT the cursor in it`() {
        // Prepare
        val expected = listOf("rate")

        // Do
        screen().use {
            it.click("Сохранить")
            focused.clear()
            form.failed("rate")
            it.frames()
        }
        val actual = focused

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no guard around EXPECT Esc to ask all the same`() {
        // Prepare
        val expected = true

        // Do
        val actual = screen(shell = null).use {
            it.press(Key.Escape)
            it.has("Есть несохранённые правки")
        }

        // Check
        assertEquals(expected, actual)
    }
}
