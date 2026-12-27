package app.moneta.core.designsystem.component

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/** A pressed key. [key] is the physical one, whatever the layout; [command] — Ctrl or Cmd. */
@Immutable
data class MtShortcut(val key: Key, val command: Boolean = false, val shift: Boolean = false)

internal val UndoShortcut = MtShortcut(Key.Z, command = true)

/**
 * The shortcut of [event], or `null` for a release, a modifier alone, anything with Alt (AltGr types characters) and
 * Esc, which stays the system «back». Keys of the number pad count as the main ones.
 */
fun shortcutOf(event: KeyEvent): MtShortcut? = shortcutOf(
    key = event.key,
    codePoint = event.utf16CodePoint,
    down = event.type == KeyEventType.KeyDown,
    command = event.isCtrlPressed || event.isMetaPressed,
    alt = event.isAltPressed,
    shift = event.isShiftPressed,
)

internal fun shortcutOf(
    key: Key,
    codePoint: Int,
    down: Boolean,
    command: Boolean,
    alt: Boolean,
    shift: Boolean,
): MtShortcut? {
    if (!down || alt || key == Key.Escape || key in modifierKeys) return null
    return MtShortcut(physicalKey(key, codePoint), command, shift)
}

private val letterKeys = listOf(
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
)
private val digitKeys = listOf(
    Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine,
)
private val numPadKeys = listOf(
    Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4,
    Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9,
)
private val modifierKeys = setOf(
    Key.ShiftLeft, Key.ShiftRight, Key.CtrlLeft, Key.CtrlRight, Key.AltLeft, Key.AltRight,
    Key.MetaLeft, Key.MetaRight, Key.CapsLock,
)

/** ЙЦУКЕН letters by the QWERTY key they sit on. */
private val cyrillicKeys: Map<Char, Key> =
    "йцукенгшщзфывапролдячсмить".zip("qwertyuiopasdfghjklzxcvbnm") { cyrillic, latin ->
        cyrillic to letterKeys[latin - 'a']
    }.toMap()

/**
 * Browsers, macOS and Windows report the physical key in any layout; AWT on Linux may report a key of its own for a
 * Cyrillic letter, so there the typed character tells the place.
 */
private fun physicalKey(key: Key, codePoint: Int): Key {
    val numPad = numPadKeys.indexOf(key)
    return when {
        numPad >= 0 -> digitKeys[numPad]
        key == Key.NumPadEnter -> Key.Enter
        key in letterKeys || key in digitKeys -> key
        else -> cyrillicKeys[codePoint.toChar().lowercaseChar()] ?: key
    }
}

/** Combinations a text field needs for itself, even when it has nothing to do with them (nothing to undo). */
private val fieldCommandKeys = setOf(
    Key.A, Key.C, Key.V, Key.X, Key.Y, Key.Z, Key.Backspace, Key.Delete,
    Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown,
)

/** The handlers connected under one [MtShortcutRoot] and the rules of when they stay silent. */
internal class ShortcutRegistry {
    private val handlers = mutableListOf<(MtShortcut) -> Boolean>()

    /** Text input sessions open now. */
    private val inputs = mutableSetOf<Any>()
    val textInputs: Int get() = inputs.size

    fun inputStarted(): Any = Any().also { inputs += it }

    fun inputEnded(input: Any) {
        inputs -= input
    }

    /** The field has closed: its session ends a frame later, and the keys are not for it any more. */
    fun fieldClosed() = inputs.clear()

    fun connect(handler: (MtShortcut) -> Boolean) {
        handlers += handler
    }

    fun disconnect(handler: (MtShortcut) -> Boolean) {
        handlers -= handler
    }

    fun dispatch(shortcut: MtShortcut, formOpen: Boolean): Boolean {
        if (silent(shortcut, formOpen, textInputs > 0)) return false
        return handlers.toList().asReversed().any { it(shortcut) }
    }

    /** From the owner of the page's keys: whether a field is open is what it says, not what the platform still thinks. */
    fun press(shortcut: MtShortcut, inField: Boolean): Boolean {
        if (silent(shortcut, formOpen(), inField)) return false
        return handlers.toList().asReversed().any { it(shortcut) }
    }

    var formOpen: () -> Boolean = { false }

    /** «Back» for an Esc nobody took. */
    var back: () -> Unit = {}

    /** A press anywhere under the root but in the layers over it, in window pixels. */
    val presses = mutableListOf<(Offset) -> Unit>()

    /** Something under the root has the focus, and not the root itself, which holds it for nobody. */
    var focusTaken = false
        set(value) {
            field = value
            if (value) focusListeners.toList().forEach { it() }
        }
    val focusListeners = mutableListOf<() -> Unit>()

    /** A combination a field has no use for and passes on itself: the silence of open fields is not for it. */
    fun pass(shortcut: MtShortcut) {
        handlers.toList().asReversed().any { it(shortcut) }
    }

    private fun silent(shortcut: MtShortcut, formOpen: Boolean, inField: Boolean): Boolean = when {
        inField -> !shortcut.command || shortcut.key in fieldCommandKeys
        formOpen -> !shortcut.command && (shortcut.key in letterKeys || shortcut.key in digitKeys)
        else -> false
    }
}

private val LocalShortcuts = staticCompositionLocalOf<ShortcutRegistry?> { null }

/** For a field that passes a combination on or closes before its session ends. */
@Composable
internal fun currentShortcuts(): ShortcutRegistry? = LocalShortcuts.current

/**
 * An Esc pressed in a text field does not become «back» by itself. So in the browser: keys of its hidden `<input>` go to
 * Compose only, the window turns into «back» what is pressed on the canvas. Tests may provide the other value.
 */
internal val LocalFieldEscapeLost = staticCompositionLocalOf { platformFieldEscapeLost }

internal expect val platformFieldEscapeLost: Boolean

/**
 * Root of the shell's keyboard: holds the focus while nothing else does and gives the keys no field, table or menu took
 * to the [MtShortcuts] below. Silent: everything without Ctrl/Cmd while a text field is open, letters and digits while
 * an editor is attached to [LocalLeaveGuard]. Where the platform loses the Esc of a field, one nobody took is «back»
 * from here. Not [enabled] — takes no focus and no keys.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MtShortcutRoot(enabled: Boolean = true, content: @Composable () -> Unit) {
    val registry = remember { ShortcutRegistry() }
    val guard = LocalLeaveGuard.current
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val textInput = remember(registry) {
        PlatformTextInputInterceptor { request, next ->
            val input = registry.inputStarted()
            try {
                next.startInputMethod(request)
            } finally {
                registry.inputEnded(input)
            }
        }
    }
    val fieldBack = rememberFieldBack()
    var origin by remember { mutableStateOf(Offset.Zero) }
    SideEffect {
        registry.formOpen = { guard?.formOpen == true }
        registry.back = { fieldBack?.backCompleted() }
    }
    LaunchedEffect(enabled, focused) {
        if (enabled && !focused) {
            // A frame for whoever closed to give the focus to its opener first.
            withFrameNanos {}
            if (!focused) requester.requestFocus()
        }
    }
    val keys = if (enabled) {
        Modifier
            .onKeyEvent { event ->
                // A menu, a dialog and a field in a table cell have taken their Esc before this.
                if (fieldBack != null && registry.textInputs > 0 && event.isEscapeDown) {
                    fieldBack.backCompleted()
                    return@onKeyEvent true
                }
                shortcutOf(event)?.let { registry.dispatch(it, guard?.formOpen == true) } == true
            }
            .onFocusChanged {
                focused = it.hasFocus
                registry.focusTaken = it.hasFocus && !it.isFocused
            }
            .onGloballyPositioned { origin = it.positionInWindow() }
            .pointerInput(registry) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) {
                            val at = origin + event.changes.first().position
                            registry.presses.toList().forEach { it(at) }
                        }
                    }
                }
            }
            .focusRequester(requester)
            .focusable()
    } else {
        Modifier
    }
    InterceptPlatformTextInput(textInput) {
        CompositionLocalProvider(LocalShortcuts provides registry) {
            Box(keys, propagateMinConstraints = true) { content() }
        }
    }
}

private val KeyEvent.isEscapeDown: Boolean get() = key == Key.Escape && type == KeyEventType.KeyDown

/** «Back» for the Esc of a text field, or `null` where the platform does not lose it. */
@Composable
private fun rememberFieldBack(): DirectNavigationEventInput? {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    if (!LocalFieldEscapeLost.current || dispatcher == null) return null
    val input = remember(dispatcher) { DirectNavigationEventInput() }
    DisposableEffect(dispatcher, input) {
        dispatcher.addInput(input)
        onDispose { dispatcher.removeInput(input) }
    }
    return input
}

/**
 * [MtShortcutRoot] for what a dialog or a sheet shows, whose keys pass by the root: where the platform loses the Esc of
 * a field, it is «back» from here. The modifier given to [content] goes on a parent of the fields.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MtFieldEscape(content: @Composable (Modifier) -> Unit) {
    val back = rememberFieldBack()
    if (back == null) {
        content(Modifier)
        return
    }
    var textInputs by remember { mutableStateOf(0) }
    val textInput = remember {
        PlatformTextInputInterceptor { request, next ->
            textInputs++
            try {
                next.startInputMethod(request)
            } finally {
                textInputs--
            }
        }
    }
    InterceptPlatformTextInput(textInput) {
        content(
            Modifier.onKeyEvent { event ->
                (textInputs > 0 && event.isEscapeDown).also { if (it) back.backCompleted() }
            },
        )
    }
}

/**
 * Shortcuts of a part of the screen, while it is composed. [onKey] returns `true` when it took the key; the one
 * connected last is asked first. Does nothing without an [MtShortcutRoot] above.
 */
@Composable
fun MtShortcuts(enabled: Boolean = true, onKey: (MtShortcut) -> Boolean) {
    val registry = LocalShortcuts.current ?: return
    val current by rememberUpdatedState(onKey)
    val on by rememberUpdatedState(enabled)
    DisposableEffect(registry) {
        val handler: (MtShortcut) -> Boolean = { on && current(it) }
        registry.connect(handler)
        onDispose { registry.disconnect(handler) }
    }
}
