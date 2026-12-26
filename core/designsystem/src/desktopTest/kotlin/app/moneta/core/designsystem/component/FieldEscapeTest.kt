package app.moneta.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlin.test.Test
import kotlin.test.assertEquals

/** A browser: an Esc from a text field reaches Compose only, never the «back» of the window. */
class FieldEscapeTest {

    private val log = mutableListOf<String>()
    private val guard = MtLeaveGuard()

    private fun form(dirty: Boolean) = TestScreen {
        CompositionLocalProvider(LocalLeaveGuard provides guard, LocalFieldEscapeLost provides true) {
            MtShortcutRoot {
                val form = rememberMtFormState()
                MtCardForm("Счёт", dirty = dirty, onSave = {}, onClose = { log += "close" }, state = form) {
                    BasicTextField("", {}, Modifier.formField(form, "name", first = true))
                }
            }
        }
    }

    /** The window's own handling is left out: [TestScreen.press] adds it only for an Esc nothing took. */
    @Test
    fun `WHEN Esc is pressed in a field of an unchanged form EXPECT it closed once`() {
        // Prepare
        val expected = listOf("close")

        // Do
        form(dirty = false).use { it.press(Key.Escape) }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed in a field of a changed form EXPECT the question and the form open`() {
        // Prepare
        val expected = true to emptyList<String>()

        // Do
        val actual = form(dirty = true).use {
            it.press(Key.Escape)
            guard.asking to log.toList()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed again on the question EXPECT it gone`() {
        // Prepare
        val expected = false

        // Do
        val actual = form(dirty = true).use {
            it.press(Key.Escape)
            it.press(Key.Escape)
            guard.asking
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed in a field of a screen with a keypad EXPECT back and not the keypad`() {
        // Prepare
        val expected = listOf("back")

        // Do
        TestScreen {
            CompositionLocalProvider(LocalFieldEscapeLost provides true) {
                MtShortcutRoot {
                    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None)) { log += "back" }
                    val keys = rememberKeypadFocus()
                    Box(Modifier.fillMaxSize().keypadHardwareKeys(keys, onKey = {}, onDismiss = { log += "dismiss" })) {
                        val field = remember { FocusRequester() }
                        BasicTextField("", {}, Modifier.focusRequester(field))
                        LaunchedEffect(Unit) { field.requestFocus() }
                    }
                }
            }
        }.use { it.press(Key.Escape) }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Esc is pressed in a search field beside a card EXPECT only the card closed`() {
        // Prepare
        val card = mutableStateOf<String?>("card")
        val expected = null to emptyList<String>()

        // Do
        TestScreen(width = 1400) {
            CompositionLocalProvider(LocalFieldEscapeLost provides true) {
                MtShortcutRoot {
                    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None)) { log += "section" }
                    MtCardLayout(
                        state = rememberMtCardState(card),
                        main = {
                            Box(Modifier.fillMaxSize()) {
                                val search = remember { FocusRequester() }
                                BasicTextField("", {}, Modifier.focusRequester(search))
                                LaunchedEffect(Unit) { search.requestFocus() }
                            }
                        },
                        card = {},
                    )
                }
            }
        }.use { it.press(Key.Escape) }
        val actual = card.value to log.toList()

        // Check
        assertEquals(expected, actual)
    }
}
