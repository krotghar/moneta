package app.moneta.feature.currency.calculator

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcutRoot
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.money.CurrencyCode
import app.moneta.testing.SwingThreadRule
import kotlinx.datetime.LocalDate
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

class CalculatorKeysTest {
    @get:Rule
    val swing = SwingThreadRule()

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun `WHEN the focus left the calculator keys EXPECT a digit not given to the shell`() {
        // Prepare
        val outside = FocusRequester()
        val taken = mutableListOf<MtShortcut>()
        val state = buildCalculatorState(emptyMap(), CalcExpression(), CurrencyCode("AMD"), LocalDate(2026, 12, 1))
        val scene = ImageComposeScene(1440, 900, Density(1f)) {
            CompositionLocalProvider(
                LocalWindowLayout provides WindowLayout(1440.dp, 900.dp),
                LocalLeaveGuard provides MtLeaveGuard(),
            ) {
                MonetaTheme(darkTheme = false) {
                    MtShortcutRoot {
                        MtShortcuts { taken.add(it) }
                        Column {
                            Box(Modifier.size(20.dp).focusRequester(outside).focusable())
                            CurrencyCalculatorContent(state, onBack = {}, onKey = {}, onSelect = {})
                        }
                    }
                }
            }
        }
        var time = 0L
        fun frames() = repeat(12) {
            time += 16_000_000L
            scene.render(time)
        }
        frames()
        outside.requestFocus()
        frames()
        val expected = emptyList<MtShortcut>()

        // Do
        scene.sendKeyEvent(KeyEvent(Key.Two, KeyEventType.KeyDown, codePoint = '2'.code))
        frames()
        val actual = taken.toList()
        scene.close()

        // Check
        assertEquals(expected, actual)
    }
}
