package app.moneta.core.designsystem.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.designsystem.table.MtTableState
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class MtCardFocusTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val shown = mutableStateOf<String?>(null)
    private val heard = mutableListOf<MtShortcut>()
    private val currents = mutableListOf<String>()
    private lateinit var table: MtTableState<String>

    /** A section inside the shell, its search field first; the card takes the focus into a field of its own. */
    private fun screen(main: @Composable () -> Unit = {}) = TestScreen(width = 1400) {
        CompositionLocalProvider(LocalTouchInput provides false) {
            MtShortcutRoot {
                MtShortcuts { heard.add(it).let { true } }
                MtCardLayout(
                    state = rememberMtCardState(shown),
                    main = {
                        Column(Modifier.fillMaxSize()) {
                            BasicTextField("", {})
                            main()
                        }
                    },
                    card = {
                        val field = remember { FocusRequester() }
                        BasicTextField("", {}, Modifier.focusRequester(field))
                        LaunchedEffect(Unit) { field.requestFocus() }
                    },
                )
            }
        }
    }

    private fun TestScreen.openAndCloseCard() {
        shown.value = "card"
        frames()
        shown.value = null
        frames()
    }

    @Test
    fun `WHEN a card opened without the focus in the section is closed EXPECT the shortcuts heard`() {
        // Prepare
        val expected = listOf(MtShortcut(Key.Z, command = true), MtShortcut(Key.One))

        // Do
        screen().use {
            it.openAndCloseCard()
            heard.clear()
            it.press(Key.Z, command = true)
            it.press(Key.One)
        }
        val actual = heard

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the table had the focus before the card EXPECT the arrow to move its row after`() {
        // Prepare
        val rows = List(5) { "row$it" }
        val expected = "row1"

        // Do
        screen(
            main = {
                table = rememberMtTableState()
                MtTable(
                    rows, { it }, listOf(MtTableColumn<String>("name", "Название", 200.dp) { text(it) }), table, { it },
                    onHit = {}, onCurrent = { currents += it },
                )
            },
        ).use {
            // The first row: under the search field and the table header.
            it.click(100f, table.view.origin.y + 18f)
            it.openAndCloseCard()
            it.press(Key.DirectionDown)
        }
        val actual = currents.lastOrNull()

        // Check
        assertEquals(expected, actual)
    }
}
