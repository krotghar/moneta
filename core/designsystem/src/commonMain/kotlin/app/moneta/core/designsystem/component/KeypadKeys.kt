package app.moneta.core.designsystem.component

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint

/**
 * Focus of a screen with [Keypad] or [CalcKeypad] for the physical keyboard: on a wide window it is requested once the
 * screen opens, so typing goes to the keypad at once. On a narrow one (a phone) nothing is requested.
 * Request it again after a text field of the screen gives its focus away.
 */
@Composable
fun rememberKeypadFocus(): FocusRequester {
    val focus = remember { FocusRequester() }
    val wide = isWideLayout()
    LaunchedEffect(focus, wide) { if (wide) focus.requestFocus() }
    return focus
}

/**
 * Physical keyboard for [Keypad]: digits, `,` or `.`, `+`, `-`, Backspace; Enter — [onDone], Delete — [onClear],
 * Esc — [onDismiss]. Goes on the screen's root with the [focus] of [rememberKeypadFocus]; a focused text field inside
 * takes its own keys first. Keys with Ctrl, Alt or Cmd are left to the system.
 */
fun Modifier.keypadHardwareKeys(
    focus: FocusRequester,
    onKey: (KeypadKey) -> Unit,
    onDone: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
): Modifier = onKeyEvent { event ->
    event.type == KeyEventType.KeyDown && !(event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) &&
        handleKeypadKey(event.key, event.utf16CodePoint, onKey, onDone, onClear, onDismiss)
}.focusRequester(focus).focusable()

/**
 * Physical keyboard for [CalcKeypad]: digits, `,` or `.`, `+ - * /` (and `× ÷`), Backspace, Delete — `C`, Enter or `=` —
 * `=`; Esc — [onDismiss]. Placed as [keypadHardwareKeys].
 */
fun Modifier.calcKeypadHardwareKeys(
    focus: FocusRequester,
    onKey: (CalcKey) -> Unit,
    onDismiss: (() -> Unit)? = null,
): Modifier = onKeyEvent { event ->
    event.type == KeyEventType.KeyDown && !(event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) &&
        handleCalcKey(event.key, event.utf16CodePoint, onKey, onDismiss)
}.focusRequester(focus).focusable()

/** `true` when the key was taken. */
internal fun handleKeypadKey(
    key: Key,
    codePoint: Int,
    onKey: (KeypadKey) -> Unit,
    onDone: (() -> Unit)?,
    onClear: (() -> Unit)?,
    onDismiss: (() -> Unit)?,
): Boolean {
    when (key) {
        Key.Enter, Key.NumPadEnter -> return call(onDone)
        Key.Escape -> return call(onDismiss)
        Key.Delete -> return call(onClear)
    }
    val input = when (val char = codePoint.toChar()) {
        '\b' -> KeypadKey.Backspace
        in '0'..'9' -> KeypadKey.Digit(char - '0')
        ',', '.' -> KeypadKey.Comma
        '+' -> KeypadKey.Plus
        '-', '−' -> KeypadKey.Minus
        else -> when (key) {
            Key.Backspace -> KeypadKey.Backspace
            Key.NumPadAdd -> KeypadKey.Plus
            Key.NumPadSubtract -> KeypadKey.Minus
            Key.NumPadDot, Key.NumPadComma -> KeypadKey.Comma
            else -> return false
        }
    }
    onKey(input)
    return true
}

/** `true` when the key was taken. */
internal fun handleCalcKey(key: Key, codePoint: Int, onKey: (CalcKey) -> Unit, onDismiss: (() -> Unit)?): Boolean {
    when (key) {
        Key.Escape -> return call(onDismiss)
    }
    val input = when (val char = codePoint.toChar()) {
        '\b' -> CalcKey.Backspace
        '\n', '\r', '=' -> CalcKey.Equals
        in '0'..'9' -> CalcKey.Digit(char - '0')
        ',', '.' -> CalcKey.Comma
        '+' -> CalcKey.Plus
        '-', '−' -> CalcKey.Minus
        '*', '×' -> CalcKey.Times
        '/', '÷' -> CalcKey.Divide
        else -> when (key) {
            Key.Delete -> CalcKey.Clear
            Key.Backspace -> CalcKey.Backspace
            Key.Enter, Key.NumPadEnter, Key.NumPadEquals -> CalcKey.Equals
            Key.NumPadAdd -> CalcKey.Plus
            Key.NumPadSubtract -> CalcKey.Minus
            Key.NumPadMultiply -> CalcKey.Times
            Key.NumPadDivide -> CalcKey.Divide
            Key.NumPadDot, Key.NumPadComma -> CalcKey.Comma
            else -> return false
        }
    }
    onKey(input)
    return true
}

private fun call(action: (() -> Unit)?): Boolean {
    action?.invoke()
    return action != null
}
