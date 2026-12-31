package app.moneta.core.designsystem.component

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The way of a browser: the clipboard comes with an event of the page. */
class AmountPasteTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val page = FakePage()
    private var before: KeyPage? = null
    private val pasted = mutableListOf<String>()

    @BeforeTest
    fun setUp() {
        before = keyPage
        keyPage = page
    }

    @AfterTest
    fun tearDown() {
        keyPage = before
    }

    private fun screen() = TestScreen {
        Box(Modifier.amountPaste { pasted += it }) {
            Box(Modifier.size(40.dp).focusable()) { Text("Сумма") }
        }
    }

    @Test
    fun `WHEN pasted with the focus in the form EXPECT the text given to the amount`() {
        // Prepare
        val expected = listOf("13 200,50")

        // Do
        screen().use {
            it.focus("Сумма")
            page.paste("13 200,50")
        }
        val actual = pasted

        // Check
        assertEquals<List<String>>(expected, actual)
    }

    @Test
    fun `WHEN pasted with the focus elsewhere or in an input EXPECT nothing for the amount`() {
        // Prepare
        val expected = emptyList<String>() to listOf(false, false)

        // Do
        val taken = screen().use {
            val elsewhere = page.paste("1")
            it.focus("Сумма")
            page.active = FakeElement(text = "обед")
            listOf(elsewhere, page.paste("2"))
        }
        val actual = pasted.toList() to taken

        // Check
        assertEquals(expected, actual)
    }
}
