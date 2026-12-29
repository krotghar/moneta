package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.KeypadKey

private val KeyHeight = 46.dp
private val Gap = 6.dp

/** The height of the keypad without the home indicator, in points: the native side reserves it. */
const val IOS_KEYPAD_HEIGHT: Double = 4 * 46.0 + 3 * 6.0 + 8.0 + 6.0

/** The keypad of amounts in the look of the system one: `1 2 3 ⌫ / 4 5 6 + / 7 8 9 − / , 0 00 ✓`. */
@Composable
fun IosKeypad(onKey: (KeypadKey) -> Unit, onDone: () -> Unit, onClear: () -> Unit, doneEnabled: Boolean, doneLabel: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(start = Gap, end = Gap, top = 8.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(Gap)) {
        Line {
            Digit(1, onKey); Digit(2, onKey); Digit(3, onKey)
            Key("Стереть", { onKey(KeypadKey.Backspace) }, plain = true, onLongClick = onClear) { SfSymbol("delete.left", 21f, IosTheme.colors.label) }
        }
        Line {
            Digit(4, onKey); Digit(5, onKey); Digit(6, onKey)
            Key("Плюс", { onKey(KeypadKey.Plus) }, plain = true) { KeyText("+") }
        }
        Line {
            Digit(7, onKey); Digit(8, onKey); Digit(9, onKey)
            Key("Минус", { onKey(KeypadKey.Minus) }, plain = true) { KeyText("\u2212") }
        }
        Line {
            Key("Запятая", { onKey(KeypadKey.Comma) }) { KeyText(",") }
            Digit(0, onKey)
            Key("Два нуля", { onKey(KeypadKey.DoubleZero) }) { KeyText("00") }
            Key(doneLabel, onDone, accent = true, enabled = doneEnabled) { SfSymbol("checkmark", 19f, IosTheme.colors.onTint, bold = true) }
        }
    }
}

@Composable
private fun Line(content: @Composable RowScope.() -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(Gap), content = content)

@Composable
private fun RowScope.Digit(value: Int, onKey: (KeypadKey) -> Unit) =
    Key(value.toString(), { onKey(KeypadKey.Digit(value)) }) { KeyText(value.toString()) }

@Composable
private fun KeyText(text: String) = IosText(text, TextStyle(fontSize = 25.sp, lineHeight = 30.sp), IosTheme.colors.label)

@Composable
private fun RowScope.Key(
    label: String,
    onClick: () -> Unit,
    plain: Boolean = false,
    accent: Boolean = false,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = IosTheme.colors
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val face = when {
        accent -> colors.tint.copy(alpha = if (!enabled) 0.4f else if (pressed) 0.7f else 1f)
        // A pressed key of the system keyboard turns into the colour of the keyboard and back.
        plain -> if (pressed) colors.key else colors.key.copy(alpha = 0f)
        pressed -> colors.key.copy(alpha = 0.4f)
        else -> colors.key
    }
    Box(
        Modifier
            .weight(1f)
            .height(KeyHeight)
            .clip(RoundedCornerShape(9.dp))
            .background(face)
            .combinedClickable(touches, indication = null, enabled = enabled, role = Role.Button, onLongClick = onLongClick) {
                IosTrace.mark("key $label")
                onClick()
            }
            // The sign on the key would be read after its name.
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if (enabled) onClick { onClick(); true } else disabled()
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}
