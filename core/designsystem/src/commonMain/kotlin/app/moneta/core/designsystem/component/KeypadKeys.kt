package app.moneta.core.designsystem.component

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint

/** There is nothing but a finger, though the platform may have a mouse and a keyboard: a tablet with the web version. */
val LocalFingerOnly = staticCompositionLocalOf { false }

/** [Keypad] is drawn on a phone and under a finger; a wide window with a keyboard types the amount on it. */
@Composable
fun drawsKeypad(): Boolean = !isWideLayout() || LocalTouchInput.current || LocalFingerOnly.current

/**
 * Physical keyboard of a screen with [Keypad] or [CalcKeypad]. Enabled only on a wide window: there the focus is
 * requested once the screen opens, so typing goes to the keypad at once. On a narrow one (a phone) the modifiers add
 * nothing — no focus stop, no key handler.
 */
@Stable
class KeypadFocus internal constructor(val enabled: Boolean, internal val fieldEscapeLost: Boolean) {
    internal val requester = FocusRequester()
    internal val gate = ActionKeyGate()

    /** The screen's root itself has the focus, not a field or a button inside it. */
    internal var onItself = false

    /**
     * An Esc from inside is left alone where a field's release never comes: waiting for it would swallow the key, and
     * it has to reach [MtShortcutRoot].
     */
    internal fun leaves(key: Key): Boolean = fieldEscapeLost && !onItself && key == Key.Escape

    /** Takes the focus back, e.g. after a text field of the screen gives it away. Does nothing when not [enabled]. */
    fun requestFocus() {
        if (enabled) requester.requestFocus()
    }
}

@Composable
fun rememberKeypadFocus(): KeypadFocus {
    val wide = isWideLayout()
    val lost = LocalFieldEscapeLost.current
    val focus = remember(wide, lost) { KeypadFocus(wide, lost) }
    LaunchedEffect(focus) { focus.requestFocus() }
    return focus
}

/**
 * Physical keyboard for [Keypad]: digits, `,` or `.`, `+`, `-`, Backspace; Enter — [onDone], Delete — [onClear],
 * Esc — [onDismiss], each once on release. Goes on the screen's root with the [focus] of [rememberKeypadFocus];
 * a focused text field inside takes its own keys first. Keys with Ctrl, Alt or Cmd are left to the system.
 */
fun Modifier.keypadHardwareKeys(
    focus: KeypadFocus,
    onKey: (KeypadKey) -> Unit,
    onDone: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
): Modifier = if (!focus.enabled) {
    this
} else {
    onKeyEvent { !focus.leaves(it.key) && handleKeypadKey(it.press, focus.gate, onKey, onDone, onClear, onDismiss) }
        .focusRequester(focus.requester)
        .onFocusChanged { focus.onItself = it.isFocused }
        .focusable()
}

/**
 * Digits and the other keys of an amount that nothing inside has taken, for a form that answers Enter and Esc itself.
 */
@Composable
fun Modifier.amountKeys(onKey: (KeypadKey) -> Unit, onClear: () -> Unit): Modifier {
    val gate = remember { ActionKeyGate() }
    return onKeyEvent { handleKeypadKey(it.press, gate, onKey, onDone = null, onClear = onClear, onDismiss = null) }
}

/**
 * Physical keyboard for [CalcKeypad]: digits, `,` or `.`, `+ - * /` (and `× ÷`), Backspace, Delete — `C`, Enter or `=` —
 * `=`; Esc — [onDismiss] on release. Placed as [keypadHardwareKeys].
 */
fun Modifier.calcKeypadHardwareKeys(
    focus: KeypadFocus,
    onKey: (CalcKey) -> Unit,
    onDismiss: (() -> Unit)? = null,
): Modifier = if (!focus.enabled) {
    this
} else {
    onKeyEvent { !focus.leaves(it.key) && handleCalcKey(it.press, focus.gate, onKey, onDismiss) }
        .focusRequester(focus.requester)
        .onFocusChanged { focus.onItself = it.isFocused }
        .focusable()
}

internal data class KeyPress(val key: Key, val codePoint: Int, val down: Boolean, val withModifier: Boolean = false)

private val KeyEvent.press: KeyPress
    get() = KeyPress(key, utf16CodePoint, type == KeyEventType.KeyDown, isCtrlPressed || isAltPressed || isMetaPressed)

/**
 * Runs an action key (Enter, Esc, Delete) once on its release, after its own press: a held key repeats only presses,
 * and a release whose press went elsewhere (e.g. Enter that opened this screen) is ignored.
 */
internal class ActionKeyGate {
    private var pressed: Key? = null

    fun handle(press: KeyPress, action: (() -> Unit)?): Boolean {
        if (action == null) return false
        if (press.down) {
            pressed = press.key
            return true
        }
        if (pressed != press.key) return false
        pressed = null
        action()
        return true
    }
}

/** `true` when the key was taken. */
internal fun handleKeypadKey(
    press: KeyPress,
    gate: ActionKeyGate,
    onKey: (KeypadKey) -> Unit,
    onDone: (() -> Unit)?,
    onClear: (() -> Unit)?,
    onDismiss: (() -> Unit)?,
): Boolean {
    if (press.withModifier) return false
    when (press.key) {
        Key.Enter, Key.NumPadEnter -> return gate.handle(press, onDone)
        Key.Escape -> return gate.handle(press, onDismiss)
        Key.Delete -> return gate.handle(press, onClear)
    }
    if (!press.down) return false
    val input = when (val char = press.codePoint.toChar()) {
        '\b' -> KeypadKey.Backspace
        in '0'..'9' -> KeypadKey.Digit(char - '0')
        ',', '.' -> KeypadKey.Comma
        '+' -> KeypadKey.Plus
        '-', '−' -> KeypadKey.Minus
        else -> when (press.key) {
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
internal fun handleCalcKey(
    press: KeyPress,
    gate: ActionKeyGate,
    onKey: (CalcKey) -> Unit,
    onDismiss: (() -> Unit)?,
): Boolean {
    if (press.withModifier) return false
    if (press.key == Key.Escape) return gate.handle(press, onDismiss)
    if (!press.down) return false
    val input = when (val char = press.codePoint.toChar()) {
        '\b' -> CalcKey.Backspace
        '\n', '\r', '=' -> CalcKey.Equals
        in '0'..'9' -> CalcKey.Digit(char - '0')
        ',', '.' -> CalcKey.Comma
        '+' -> CalcKey.Plus
        '-', '−' -> CalcKey.Minus
        '*', '×' -> CalcKey.Times
        '/', '÷' -> CalcKey.Divide
        else -> when (press.key) {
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
