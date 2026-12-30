package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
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

// A key of [IosKeypad], 46 high and 6 from the next one, with a half of the room around it.
private val CellHeight = 52.dp
private val Around = 3.dp

private const val PRESSED_MILLIS = 80L

/** Less than this is a finger that slid. */
private val SWIPE = 40.dp

/**
 * [IosKeypad] to the eye, in the same [IOS_KEYPAD_HEIGHT], for a sheet. The room between the keys belongs to them, a finger
 * may slide off its key, and a fast hand loses nothing: see [Presses]. The native side keeps the swipe of the sheet off it.
 */
@Composable
fun IosEntryKeypad(onKey: (KeypadKey) -> Unit, onDone: () -> Unit, onClear: () -> Unit, doneEnabled: Boolean, doneLabel: String, modifier: Modifier = Modifier) {
    val presses = remember { Presses() }
    @Composable
    fun RowScope.Digit(value: Int) = Cell(presses, value.toString(), { onKey(KeypadKey.Digit(value)) }) { Sign(value.toString()) }
    Column(modifier.fillMaxWidth().padding(start = Around, end = Around, top = 5.dp, bottom = Around)) {
        Row {
            Digit(1); Digit(2); Digit(3)
            Cell(presses, "Стереть", { onKey(KeypadKey.Backspace) }, plain = true, onHold = onClear) { MtIcon("backspace", size = 24.dp, tint = IosTheme.colors.label) }
        }
        Row {
            Digit(4); Digit(5); Digit(6)
            Cell(presses, "Плюс", { onKey(KeypadKey.Plus) }, plain = true) { Sign("+") }
        }
        Row {
            Digit(7); Digit(8); Digit(9)
            Cell(presses, "Минус", { onKey(KeypadKey.Minus) }, plain = true) { Sign("\u2212") }
        }
        Row {
            Cell(presses, "Запятая", { onKey(KeypadKey.Comma) }) { Sign(",") }
            Digit(0)
            Cell(presses, "Два нуля", { onKey(KeypadKey.DoubleZero) }) { Sign("00") }
            Cell(presses, doneLabel, onDone, accent = true, enabled = doneEnabled) { MtIcon("check", size = 24.dp, tint = IosTheme.colors.onTint) }
        }
    }
}

@Composable
private fun Sign(text: String) = IosText(text, TextStyle(fontSize = 25.sp, lineHeight = 30.sp), IosTheme.colors.label)

/**
 * A key is typed when its finger goes up, or earlier, when the next finger comes down: two thumbs type in the order they
 * touch. A finger that went further than [SWIPE] was a swipe and types nothing.
 */
private class Presses {
    private class Press(val id: PointerId, val at: Offset, val waitsUp: Boolean, val type: () -> Unit)

    private val down = mutableListOf<Press>()

    /** [waitsUp] — only its own finger types it. */
    fun begin(change: PointerInputChange, waitsUp: Boolean, type: () -> Unit) {
        val waiting = down.filter { !it.waitsUp }
        down.removeAll(waiting)
        waiting.forEach { it.type() }
        down += Press(change.id, change.position, waitsUp, type)
    }

    fun move(change: PointerInputChange, limit: Float) {
        down.removeAll { it.id == change.id && (change.position - it.at).getDistance() > limit }
    }

    fun end(change: PointerInputChange) {
        val press = down.firstOrNull { it.id == change.id } ?: return
        down -= press
        // The system has taken the touch away.
        if (!change.isConsumed) press.type()
    }

    /** Held long enough for another action; `false` — it is typed already or was a swipe. */
    fun hold(id: PointerId): Boolean = down.removeAll { it.id == id }
}

/** [accent] — the key that saves: only its own finger types it. */
@Composable
private fun RowScope.Cell(
    presses: Presses,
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
    var fingers by remember { mutableIntStateOf(0) }
    val pressed = fingers > 0
    val active by rememberUpdatedState(enabled)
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
            .pointerInput(presses) {
                val limit = SWIPE.toPx()
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { change ->
                            when {
                                change.changedToDown() -> if (active) {
                                    presses.begin(change, waitsUp = accent) { if (active) type() }
                                    fingers++
                                    if (hold != null) {
                                        scope.launch {
                                            delay(viewConfiguration.longPressTimeoutMillis)
                                            if (presses.hold(change.id)) hold?.invoke()
                                        }
                                    }
                                    change.consume()
                                }
                                change.changedToUpIgnoreConsumed() -> {
                                    presses.end(change)
                                    // A quick touch is seen too.
                                    scope.launch {
                                        delay(PRESSED_MILLIS)
                                        fingers = (fingers - 1).coerceAtLeast(0)
                                    }
                                }
                                else -> presses.move(change, limit)
                            }
                        }
                    }
                }
            }
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                if (enabled) onClick { type(); true } else disabled()
            }
            .padding(Around),
    ) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp)).background(face), contentAlignment = Alignment.Center) { content() }
    }
}
