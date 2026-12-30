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
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.CalcKey
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.icon.MtIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// A cell is a key with a half of the room around it: the keys stand 6 apart.
private val CellHeight = 52.dp
private val CalcCellHeight = 46.dp
private val Around = 3.dp

private const val PRESSED_MILLIS = 80L

/** Less than this is a finger that slid. */
private val SWIPE = 40.dp

/** The height of [IosKeypad] without the home indicator, in points: the native side reserves it. */
const val IOS_KEYPAD_HEIGHT: Double = 4 * 52.0 + 5.0 + 3.0

/**
 * The keypad of amounts in the look of the system one: `1 2 3 ⌫ / 4 5 6 + / 7 8 9 − / , 0 00 ✓`. The room between the keys
 * belongs to them, a finger may slide off its key, and a fast hand loses nothing: see [Presses]. The native side keeps the
 * swipe of the sheet off it.
 */
@Composable
fun IosKeypad(onKey: (KeypadKey) -> Unit, onDone: () -> Unit, onClear: () -> Unit, doneEnabled: Boolean, doneLabel: String, modifier: Modifier = Modifier, doneSymbol: String = "check", doneSaves: Boolean = true) {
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
            Cell(presses, doneLabel, onDone, accent = true, waitsUp = doneSaves, enabled = doneEnabled) { MtIcon(doneSymbol, size = 24.dp, tint = IosTheme.colors.onTint) }
        }
    }
}

/** The height of [IosCalcKeypad] without the home indicator, in points. */
const val IOS_CALC_KEYPAD_HEIGHT: Double = 5 * 46.0 + 5.0 + 3.0

/** The keypad of the currency calculator, a row more: `1 2 3 ⌫ / 4 5 6 + / 7 8 9 − / , 0 00 × / C ÷ =`. */
@Composable
fun IosCalcKeypad(onKey: (CalcKey) -> Unit, modifier: Modifier = Modifier) {
    val presses = remember { Presses() }
    @Composable
    fun RowScope.Key(label: String, key: CalcKey, sign: String = label, plain: Boolean = false) =
        Cell(presses, label, { onKey(key) }, plain = plain, height = CalcCellHeight) { Sign(sign) }

    @Composable
    fun RowScope.Digit(value: Int) = Key(value.toString(), CalcKey.Digit(value))
    Column(modifier.fillMaxWidth().padding(start = Around, end = Around, top = 5.dp, bottom = Around)) {
        Row {
            Digit(1); Digit(2); Digit(3)
            Cell(presses, "Стереть", { onKey(CalcKey.Backspace) }, plain = true, onHold = { onKey(CalcKey.Clear) }, height = CalcCellHeight) {
                MtIcon("backspace", size = 24.dp, tint = IosTheme.colors.label)
            }
        }
        Row {
            Digit(4); Digit(5); Digit(6)
            Key("Плюс", CalcKey.Plus, "+", plain = true)
        }
        Row {
            Digit(7); Digit(8); Digit(9)
            Key("Минус", CalcKey.Minus, "\u2212", plain = true)
        }
        Row {
            Key("Запятая", CalcKey.Comma, ",")
            Digit(0)
            Key("Два нуля", CalcKey.DoubleZero, "00")
            Key("Умножить", CalcKey.Times, "×", plain = true)
        }
        Row {
            Key("Очистить", CalcKey.Clear, "C", plain = true)
            Key("Разделить", CalcKey.Divide, "÷", plain = true)
            Cell(presses, "Равно", { onKey(CalcKey.Equals) }, accent = true, height = CalcCellHeight, share = 2f) { Sign("=", IosTheme.colors.onTint) }
        }
    }
}

@Composable
private fun Sign(text: String, color: Color = IosTheme.colors.label) = IosText(text, TextStyle(fontSize = 25.sp, lineHeight = 30.sp), color)

/**
 * A key is typed when its finger goes up, or earlier, when the next finger comes down: two thumbs type in the order they
 * touch. A finger that went further than [SWIPE] was a swipe and types nothing.
 */
private class Presses {
    class Press(val id: PointerId, val at: Offset, val waitsUp: Boolean, val type: () -> Unit)

    private val down = mutableListOf<Press>()

    /** [waitsUp] — only its own finger types it. */
    fun begin(change: PointerInputChange, waitsUp: Boolean, type: () -> Unit): Press {
        val waiting = down.filter { !it.waitsUp }
        down.removeAll(waiting)
        waiting.forEach { it.type() }
        return Press(change.id, change.position, waitsUp, type).also { down += it }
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
    fun hold(press: Press): Boolean = down.remove(press)
}

/** [waitsUp] — the key that saves: only its own finger types it. */
@Composable
private fun RowScope.Cell(
    presses: Presses,
    label: String,
    onType: () -> Unit,
    plain: Boolean = false,
    accent: Boolean = false,
    waitsUp: Boolean = false,
    enabled: Boolean = true,
    onHold: (() -> Unit)? = null,
    height: Dp = CellHeight,
    share: Float = 1f,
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
        // A pressed key of the system keyboard turns into the colour of the keyboard and back.
        plain -> if (pressed) colors.key else colors.key.copy(alpha = 0f)
        pressed -> colors.key.copy(alpha = 0.4f)
        else -> colors.key
    }
    Box(
        Modifier
            .weight(share)
            .height(height)
            .pointerInput(presses) {
                val limit = SWIPE.toPx()
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { change ->
                            when {
                                change.changedToDown() -> if (active) {
                                    val press = presses.begin(change, waitsUp) { if (active) type() }
                                    fingers++
                                    if (hold != null) {
                                        scope.launch {
                                            delay(viewConfiguration.longPressTimeoutMillis)
                                            if (presses.hold(press)) hold?.invoke()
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
