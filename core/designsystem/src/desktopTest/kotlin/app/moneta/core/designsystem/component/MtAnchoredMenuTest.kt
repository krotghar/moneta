package app.moneta.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class MtAnchoredMenuTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val log = mutableListOf<String>()
    private var open by mutableStateOf(false)

    private val entries = listOf(
        MtMenuEntry.Header("Еда"),
        MtMenuEntry.Item("Кафе") { log += "cafe" },
        MtMenuEntry.Item("Продукты") { log += "food" },
        MtMenuEntry.Item("Такси", keywords = "Транспорт") { log += "taxi" },
    )

    private fun screen(search: String? = null, touch: Boolean = false) = TestScreen {
        val requester = remember { FocusRequester() }
        Box(
            Modifier.fillMaxSize()
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.K) log += "under"
                    false
                }
                .focusRequester(requester)
                .clickable {
                    requester.requestFocus()
                    log += "click under"
                },
        )
        if (open) {
            CompositionLocalProvider(LocalTouchInput provides touch) {
                MtAnchoredMenu(Rect(10f, 10f, 100f, 40f), entries, { open = false; log += "dismissed" }, search)
            }
        }
    }

    private fun TestScreen.openMenu() {
        click(500f, 500f)
        log.clear()
        open = true
        frames()
    }

    @Test
    fun `WHEN the menu is closed by Esc EXPECT the focus back where it was`() {
        // Prepare
        val expected = listOf("dismissed", "under")

        // Do
        screen(search = "Категория").use {
            it.openMenu()
            it.press(Key.Escape)
            it.type('k', Key.K)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the press of Esc arrives EXPECT the menu closed`() {
        // Prepare
        val expected = listOf("dismissed")

        // Do
        screen(search = "Категория").use {
            it.openMenu()
            it.keyDown(Key.Escape)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc closes a menu over a card EXPECT the card left open`() {
        // Prepare
        val card = mutableStateOf<String?>("card")
        val expected = "card"

        // Do
        TestScreen(width = 1400) {
            MtCardLayout(
                state = rememberMtCardState(card),
                main = { Box(Modifier.fillMaxSize()) },
                card = {
                    if (open) MtAnchoredMenu(Rect(10f, 10f, 100f, 40f), entries, { open = false }, "Категория")
                },
            )
        }.use {
            open = true
            it.frames()
            it.press(Key.Escape)
        }
        val actual = card.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN clicked outside EXPECT the menu closed and the click not passed below`() {
        // Prepare
        val expected = listOf("dismissed")

        // Do
        screen().use {
            it.openMenu()
            it.click(700f, 500f)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN arrows and Enter are used EXPECT dismissal before the action of the chosen item`() {
        // Prepare
        val expected = listOf("dismissed", "food")

        // Do
        screen().use {
            it.openMenu()
            it.press(Key.DirectionDown)
            it.press(Key.DirectionDown)
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN keys are typed before the field has the focus EXPECT them searched for`() {
        // Prepare
        val expected = listOf("dismissed", "taxi")

        // Do
        // Under a finger the field has no focus, as in the first frame elsewhere.
        screen(search = "Категория", touch = true).use {
            it.openMenu()
            "такс".forEach { char -> it.type(char, Key.T) }
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing matches the search EXPECT it said so`() {
        // Prepare
        val expected = true

        // Do
        val actual = screen(search = "Категория", touch = true).use {
            it.openMenu()
            it.type('ъ', Key.RightBracket)
            it.has("Ничего не нашлось")
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the menu is opened again right after a choice EXPECT an empty search and its own choice`() {
        // Prepare
        val expected = listOf("dismissed", "taxi", "reopened", "dismissed", "food")
        val screen = TestScreen {
            CompositionLocalProvider(LocalTouchInput provides true) {
                if (open) {
                    MtAnchoredMenu(
                        Rect(10f, 10f, 100f, 40f), entries,
                        {
                            log += "dismissed"
                            open = false
                        },
                        "Категория",
                    )
                }
            }
        }

        // Do
        screen.use {
            open = true
            it.frames()
            "такс".forEach { char -> it.type(char, Key.T) }
            it.keyDownAtOnce(Key.Enter)
            // Closed and opened before a frame: the composition never sees it closed.
            open = true
            log += "reopened"
            it.frames()
            "прод".forEach { char -> it.type(char, Key.G) }
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the query is a name and a part of a group above it EXPECT Enter to take the name`() {
        // Prepare
        val ofGroups = listOf(
            MtMenuEntry.Item("Такси", keywords = "Транспорт") { log += "taxi" },
            MtMenuEntry.Item("Спорт") { log += "sport" },
        )
        val expected = listOf("sport")

        // Do
        TestScreen {
            CompositionLocalProvider(LocalTouchInput provides true) {
                if (open) MtAnchoredMenu(Rect(10f, 10f, 100f, 40f), ofGroups, { open = false }, "Категория")
            }
        }.use {
            open = true
            it.frames()
            "спорт".forEach { char -> it.type(char, Key.T) }
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @AfterTest
    fun forgetPage() {
        keyPage = platformKeyPage()
    }

    @Test
    fun `WHEN the pointer rests over the menu EXPECT Enter to take the best match`() {
        // Prepare
        // The search takes the header away, and the first item comes under the pointer by itself.
        val ofGroups = listOf(
            MtMenuEntry.Header("Транспорт"),
            MtMenuEntry.Item("Такси", keywords = "Транспорт") { log += "taxi" },
            MtMenuEntry.Item("Бензин", keywords = "Транспорт") { log += "fuel" },
            MtMenuEntry.Item("Спорт") { log += "sport" },
        )
        val expected = listOf("sport")

        // Do
        TestScreen {
            CompositionLocalProvider(LocalTouchInput provides true) {
                if (open) MtAnchoredMenu(Rect(10f, 10f, 100f, 40f), ofGroups, { open = false }, "Категория")
            }
        }.use {
            open = true
            it.frames()
            it.moveTo("Транспорт")
            it.insert("Категория", "спорт")
            it.frames()
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pointer moves to an item EXPECT Enter to take it`() {
        // Prepare
        val expected = listOf("dismissed", "taxi")

        // Do
        screen().use {
            it.openMenu()
            it.move(60f, 60f)
            it.moveTo("Такси")
            it.press(Key.Enter)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Enter is pressed twice in one frame EXPECT one choice`() {
        // Prepare
        val expected = listOf("dismissed", "cafe")

        // Do
        screen(search = "Категория").use {
            it.openMenu()
            it.keyDownAtOnce(Key.Enter)
            it.keyDownAtOnce(Key.Enter)
            it.keyDownAtOnce(Key.Escape)
            it.frames()
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a character comes to the input before the last keys of the page EXPECT all in the search`() {
        // Prepare
        val page = FakePage().also { keyPage = it }
        val expected = listOf("dismissed", "taxi")

        // Do
        screen(search = "Категория").use {
            it.openMenu()
            page.press("т", "а")
            // The input is still empty.
            it.insert("Категория", "к")
            page.press("Enter")
            it.frames()
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }
}
