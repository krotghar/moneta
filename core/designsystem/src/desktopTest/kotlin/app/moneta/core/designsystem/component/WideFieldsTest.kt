package app.moneta.core.designsystem.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

class WideFieldsTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val today = LocalDate(2026, 12, 26)
    private var text by mutableStateOf("24.12.2027")
    private var date: LocalDate? = LocalDate(2027, 12, 24)
    private val log = mutableListOf<String>()

    private fun form(content: @androidx.compose.runtime.Composable (MtFormState) -> Unit) = TestScreen {
        val state = rememberMtFormState()
        MtCardForm("Счёт", dirty = true, onSave = { log += "save" }, onClose = {}, state = state) { content(state) }
    }

    @Test
    fun `WHEN the date is not understood EXPECT null given out and the error shown`() {
        // Prepare
        val expected = listOf(null, true)
        text = ""

        // Do
        val shown = TestScreen {
            MtDateFormField("Срок", text, { next, parsed -> text = next; date = parsed }, today)
        }.use {
            it.insert("Срок", "31.02")
            it.frames()
            it.has("Не похоже на дату, например 24.12")
        }
        val actual = listOf(date, shown)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day becomes known after the field is shown EXPECT the date read by it`() {
        // Prepare
        val expected: LocalDate? = LocalDate(2026, 12, 20)
        var day by mutableStateOf(LocalDate(1970, 1, 1))
        text = ""

        // Do
        TestScreen {
            MtDateFormField("Дата", text, { next, parsed -> text = next; date = parsed }, day, allowed = { it <= day })
        }.use {
            day = today
            it.frames()
            it.insert("Дата", "20.12")
            it.frames()
        }
        val actual = date

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed in a text field EXPECT the form saved`() {
        // Prepare
        val expected = listOf("save")

        // Do
        form { state ->
            MtTextFormField("Название", "Карта", {}, Modifier.formField(state, "name", first = true))
        }.use {
            it.frames()
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Space and Enter are pressed on a chip and a switch EXPECT them chosen and nothing saved`() {
        // Prepare
        val expected = listOf("Вклад", "Вклад", "true", "true")

        // Do
        form {
            MtChipsFormField("Тип", listOf("Карта", "Вклад"), "Карта", { log += it }, { it })
            MtSwitchFormField("Накопительный", false, { log += it.toString() })
        }.use {
            it.focus("Вклад")
            it.press(Key.Spacebar)
            it.press(Key.Enter)
            it.focus("Накопительный")
            it.press(Key.Spacebar)
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chips of a multiple choice are pressed EXPECT each of them reported`() {
        // Prepare
        val expected = listOf("вт", "пн")

        // Do
        form {
            MtMultiChipsFormField("Дни недели", listOf("пн", "вт"), setOf("пн"), { log += it }, { it })
        }.use {
            it.focus("вт")
            it.press(Key.Spacebar)
            it.focus("пн")
            it.press(Key.Spacebar)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }
}
