package app.moneta.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class MtCardTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val shown = mutableStateOf<String?>("first")
    private val width = mutableStateOf(1000)

    /** The window of [width], which the test changes. */
    @Composable
    private fun Cards(
        guard: MtLeaveGuard? = null,
        main: @Composable () -> Unit = { Box(Modifier.fillMaxSize()) },
        card: @Composable (String) -> Unit = { MtCardHeaderless(it) },
    ) {
        CompositionLocalProvider(
            LocalWindowLayout provides WindowLayout(width.value.dp, 600.dp),
            LocalLeaveGuard provides guard,
        ) {
            MtCardLayout(state = rememberMtCardState(shown), main = main, card = card)
        }
    }

    @Composable
    private fun MtCardHeaderless(item: String) {
        Box {
            Text(item)
            MtCardCloseButton()
        }
    }

    @Test
    fun `WHEN an empty spot of the card lying over the table is clicked EXPECT only the table click reached it`() {
        // Prepare
        val clicks = mutableListOf<String>()
        val expected = listOf("beside the card")
        TestScreen {
            Cards(main = { Box(Modifier.fillMaxSize().clickable { clicks += if (clicks.isEmpty()) "beside the card" else "under the card" }) })
        }.use {
            // Do
            it.click(100f, 300f)
            it.click(900f, 300f)
        }
        val actual = clicks

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the cross of a card without a header is clicked on a compact window EXPECT the card closed`() {
        // Prepare
        val expected: String? = null

        // Do
        TestScreen { Cards() }.use { it.click("Закрыть") }
        val actual = shown.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card stands beside the table EXPECT no cross in it`() {
        // Prepare
        width.value = 1200
        val expected = false

        // Do
        val actual = TestScreen(width = 1200) { Cards() }.use { it.has("Закрыть") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the window crosses the widths EXPECT the table composed once`() {
        // Prepare
        var made = 0
        val expected = 1

        // Do
        TestScreen(width = 1400) {
            Cards(main = { remember { made++ } })
        }.use { screen ->
            listOf(1000, 1300, 600, 1000).forEach {
                width.value = it
                screen.frames()
            }
        }
        val actual = made

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN back is pressed with a card open EXPECT the card closed`() {
        // Prepare
        val expected: String? = null

        // Do
        TestScreen { Cards() }.use { it.press(Key.Escape) }
        val actual = shown.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another item is shown EXPECT a view model of its own`() {
        // Prepare
        val models = mutableListOf<ViewModel>()
        val expected = 2

        // Do
        TestScreen {
            Cards(card = { _ ->
                val model = viewModel { CardModel() }
                if (model !in models) models += model
            })
        }.use {
            shown.value = "second"
            it.frames()
        }
        val actual = models.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a card that held the focus is closed EXPECT the table to have the keys again`() {
        // Prepare
        shown.value = null
        val log = mutableListOf<Key>()
        val expected = listOf(Key.A)
        TestScreen {
            Cards(
                main = {
                    val requester = remember { FocusRequester() }
                    Box(
                        Modifier.fillMaxSize()
                            .onKeyEvent { event -> log.add(event.key).let { false } }
                            .focusRequester(requester)
                            .clickable { requester.requestFocus() },
                    )
                },
                card = {
                    val requester = remember { FocusRequester() }
                    var focused by remember { mutableStateOf(false) }
                    BasicTextField("", {}, Modifier.focusRequester(requester).onFocusChanged { focused = it.isFocused })
                    Text("open field", Modifier.clickable { requester.requestFocus() })
                },
            )
        }.use {
            it.focusMain()
            shown.value = "first"
            it.frames()
            it.click("open field")

            // Do
            shown.value = null
            it.frames()
            log.clear()
            it.type('a', Key.A)
        }
        val actual = log.distinct()

        // Check
        assertEquals(expected, actual)
    }

    private fun TestScreen.focusMain() = click(100f, 300f)

    private class CardModel : ViewModel()
}
