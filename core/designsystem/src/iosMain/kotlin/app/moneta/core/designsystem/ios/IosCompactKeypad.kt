package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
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
import app.moneta.core.designsystem.icon.MtIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val CellHeight = 46.dp
private val Top = 4.dp
private val Side = 3.dp

/** The height of [IosCompactKeypad], in points; it stands [IOS_COMPACT_KEYPAD_UNDER] points into the room of the home indicator. */
const val IOS_COMPACT_KEYPAD_HEIGHT: Double = 4 * 46.0 + 4.0
const val IOS_COMPACT_KEYPAD_UNDER: Double = 8.0

private const val PRESSED_MILLIS = 80L

/**
 * Probe: [IosKeypad] made lower. The cells touch each other, so there is no dead room between the keys, and a key is typed
 * when the finger comes down: a sheet takes a touch that slides down by ten points for its own swipe.
 */
@Composable
fun IosCompactKeypad(onKey: (KeypadKey) -> Unit, onDone: () -> Unit, onClear: () -> Unit, doneEnabled: Boolean, doneLabel: String, modifier: Modifier = Modifier) {
    @Composable
    fun RowScope.Digit(value: Int) = Cell(value.toString(), { onKey(KeypadKey.Digit(value)) }) { Sign(value.toString()) }
    Column(modifier.fillMaxWidth().padding(top = Top)) {
        Row {
            Digit(1); Digit(2); Digit(3)
            Cell("Стереть", { onKey(KeypadKey.Backspace) }, plain = true, onHold = onClear) { MtIcon("backspace", size = 24.dp, tint = IosTheme.colors.label) }
        }
        Row {
            Digit(4); Digit(5); Digit(6)
            Cell("Плюс", { onKey(KeypadKey.Plus) }, plain = true) { Sign("+") }
        }
        Row {
            Digit(7); Digit(8); Digit(9)
            Cell("Минус", { onKey(KeypadKey.Minus) }, plain = true) { Sign("\u2212") }
        }
        Row {
            Cell("Запятая", { onKey(KeypadKey.Comma) }) { Sign(",") }
            Digit(0)
            Cell("Два нуля", { onKey(KeypadKey.DoubleZero) }) { Sign("00") }
            Cell(doneLabel, onDone, accent = true, enabled = doneEnabled) { MtIcon("check", size = 24.dp, tint = IosTheme.colors.onTint) }
        }
    }
}

@Composable
private fun Sign(text: String) = IosText(text, TextStyle(fontSize = 25.sp, lineHeight = 30.sp), IosTheme.colors.label)

/** [accent] — the key that saves: it waits for the finger to go up. */
@Composable
private fun RowScope.Cell(
    label: String,
    onType: () -> Unit,
    plain: Boolean = false,
    accent: Boolean = false,
    enabled: Boolean = true,
    onHold: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }
    val type by rememberUpdatedState(onType)
    val hold by rememberUpdatedState(onHold)
    val face = when {
        accent -> colors.tint.copy(alpha = if (!enabled) 0.4f else if (pressed) 0.7f else 1f)
        plain -> if (pressed) colors.key else colors.key.copy(alpha = 0f)
        pressed -> colors.key.copy(alpha = 0.4f)
        else -> colors.key
    }
    Box(
        Modifier
            .weight(1f)
            .height(CellHeight)
            .pointerInput(enabled, accent) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown().consume()
                    pressed = true
                    if (!accent) type()
                    val up = try {
                        withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        hold?.invoke()
                        waitForUpOrCancellation()
                    }
                    if (accent && up != null) type()
                    // A quick touch is seen too.
                    scope.launch {
                        delay(PRESSED_MILLIS)
                        pressed = false
                    }
                }
            }
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if (enabled) onClick { type(); true } else disabled()
            }
            .padding(Side),
    ) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp)).background(face), contentAlignment = Alignment.Center) { content() }
    }
}
