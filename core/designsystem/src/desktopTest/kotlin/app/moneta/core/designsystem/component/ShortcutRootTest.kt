package app.moneta.core.designsystem.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.use
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(InternalComposeUiApi::class)
class ShortcutRootTest {
    @get:Rule
    val swing = SwingThreadRule()

    private val log = mutableListOf<Key>()

    private fun ImageComposeScene.frames() = repeat(10) { render(it * 16_000_000L) }

    private fun ImageComposeScene.press(key: Key): Boolean = sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))

    private fun shell(guard: MtLeaveGuard = MtLeaveGuard(), content: @Composable () -> Unit = {}) =
        ImageComposeScene(400, 300) {
            CompositionLocalProvider(LocalLeaveGuard provides guard) {
                MtShortcutRoot {
                    Column {
                        MtShortcuts {
                            log += it.key
                            true
                        }
                        content()
                    }
                }
            }
        }

    @Composable
    private fun ValueField(focus: Boolean) {
        val requester = remember { FocusRequester() }
        var value by remember { mutableStateOf(TextFieldValue()) }
        BasicTextField(value, { value = it }, Modifier.focusRequester(requester))
        LaunchedEffect(Unit) { if (focus) requester.requestFocus() }
    }

    @Composable
    private fun StateField() {
        val requester = remember { FocusRequester() }
        BasicTextField(rememberTextFieldState(), Modifier.focusRequester(requester))
        LaunchedEffect(Unit) { requester.requestFocus() }
    }

    @Test
    fun `WHEN nothing else has the focus EXPECT the root to take the key`() {
        // Prepare
        val expected = listOf(Key.N)

        // Do
        shell().use {
            it.frames()
            it.press(Key.N)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text field with a value is focused EXPECT the letter not heard`() {
        // Prepare
        val expected = emptyList<Key>()

        // Do
        shell { ValueField(focus = true) }.use {
            it.frames()
            it.press(Key.N)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text field with a state is focused EXPECT the letter not heard`() {
        // Prepare
        val expected = emptyList<Key>()

        // Do
        shell { StateField() }.use {
            it.frames()
            it.press(Key.N)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the focused field leaves the screen EXPECT the root to hear keys again`() {
        // Prepare
        var shown by mutableStateOf(true)
        val expected = listOf(Key.N)

        // Do
        shell { if (shown) ValueField(focus = true) }.use {
            it.frames()
            shown = false
            it.frames()
            it.press(Key.N)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an editor is attached to the guard EXPECT the letter not heard`() {
        // Prepare
        val guard = MtLeaveGuard()
        guard.attach(
            object : MtGuardedForm {
                override val dirty = false
                override fun save() = Unit
                override fun close() = Unit
            },
        )
        val expected = emptyList<Key>()

        // Do
        shell(guard).use {
            it.frames()
            it.press(Key.N)
        }
        val actual = log

        // Check
        assertEquals(expected, actual)
    }
}
