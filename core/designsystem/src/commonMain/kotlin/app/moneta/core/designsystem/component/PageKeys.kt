package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** An element of the page with the focus. */
internal interface PageElement {
    /** `null` — not an input. */
    val text: String?
    val selection: TextRange?
}

/** `keydown`; not [down] — the release of a taken key. */
internal data class PageKey(
    val key: String,
    val code: String = "",
    val keyCode: Int = 0,
    val shift: Boolean = false,
    val ctrl: Boolean = false,
    val meta: Boolean = false,
    val alt: Boolean = false,
    val composing: Boolean = false,
    val repeat: Boolean = false,
    val down: Boolean = true,
)

/** `beforeinput` of [type], or a `paste`. */
internal data class PageInput(val type: String, val data: String? = null, val composing: Boolean = false)

/** The browser's page around Compose: a key is known here a frame before Compose hears of it, whatever has the focus. */
internal interface KeyPage {
    val active: PageElement?
    val isApple: Boolean

    /** In milliseconds, from any moment. */
    val now: Double

    /** Before Compose hears of anything. What a call of [owner] has taken the page is not to hear of. Returns what forgets it. */
    fun listen(owner: KeyOwner): () -> Unit

    fun onFrame(action: () -> Unit)

    /** What Compose would make of [key]. */
    fun eventOf(key: PageKey): KeyEvent
}

/** `null` where the keys come as ordinary events. */
internal expect fun platformKeyPage(): KeyPage?

/** A test puts its own here. */
internal var keyPage: KeyPage? = platformKeyPage()

/**
 * [KeyOwners] gives every character. An ordinary event is no source of them there: the code of F5 or of a dead key
 * in it is that of a letter.
 */
internal val capturesPageKeys: Boolean get() = keyPage != null

/** Whoever the keys of the page are for. `true` — taken, and nobody else is to hear of it. */
internal interface KeyOwner {
    fun onKey(key: PageKey): Boolean = false
    fun onInput(input: PageInput): Boolean = false

    /** The cursor of the input has moved; `true` — not by the user. */
    fun onCursor(): Boolean = false

    /** An input method is at work. */
    fun onOther() = Unit
}

/**
 * Who hears the keys of the page: the layer opened last, and without one the [base], such as a table the user works in.
 * One owner hears each key, at once, in the very event: neither the focus of Compose nor a frame is asked. An owner goes by
 * its own word only, and the next one is there from that moment.
 */
internal object KeyOwners : KeyOwner {
    private val layers = mutableListOf<KeyOwner>()
    var base: KeyOwner? = null
        private set
    private var page: KeyPage? = null
    private var forget: () -> Unit = {}

    private val top: KeyOwner? get() = layers.lastOrNull() ?: base

    /** A menu or a dialog is open. */
    val isLayered: Boolean get() = layers.isNotEmpty()

    fun setBase(owner: KeyOwner) {
        base = owner
        listen()
    }

    fun release(owner: KeyOwner) {
        if (base === owner) base = null
        listen()
    }

    /** What was pressed while [layer] was opening is for it. */
    fun push(layer: KeyOwner) {
        val opening = layers.lastOrNull() as? OpeningLayer
        if (opening != null) layers -= opening
        layers += layer
        listen()
        opening?.handOver()
    }

    fun remove(layer: KeyOwner) {
        layers -= layer
        listen()
    }

    fun announce() {
        val page = keyPage ?: return
        // One is open or opening already, and the keys are its.
        if (layers.isEmpty()) push(OpeningLayer(page))
    }

    private fun listen() {
        val wanted = if (layers.isEmpty() && base == null) null else keyPage
        if (wanted === page) return
        forget()
        page = wanted
        forget = wanted?.listen(this) ?: {}
    }

    override fun onKey(key: PageKey): Boolean = top?.onKey(key) == true
    override fun onInput(input: PageInput): Boolean = top?.onInput(input) == true
    override fun onCursor(): Boolean = top?.onCursor() == true
    override fun onOther() {
        top?.onOther()
    }
}

/**
 * Call when a key or a click has decided to open a menu, a dialog or another layer, before anything else: from here on the
 * keys are for the layer, and wait for it in their turn. A layer that does not come within half a second, or longer
 * where the frames are slow, gives them back to whoever had them. Harmless with a layer open already, or called again.
 */
fun mtLayerOpening() = KeyOwners.announce()

private const val OPENING_FRAMES = 15
private const val OPENING_MILLIS = 500.0

private class OpeningLayer(private val page: KeyPage) : KeyOwner {
    private val waiting = mutableListOf<() -> Unit>()
    private val until = page.now + OPENING_MILLIS
    private var frames = 0
    private var gone = false

    init {
        watch()
    }

    private fun watch(): Unit = page.onFrame {
        if (gone) return@onFrame
        if (++frames < OPENING_FRAMES || page.now < until) return@onFrame watch()
        KeyOwners.remove(this)
        handOver()
    }

    fun handOver() {
        gone = true
        waiting.forEach { it() }
    }

    override fun onKey(key: PageKey): Boolean {
        if (!key.down || !isForApp(key)) return false
        waiting += { KeyOwners.onKey(key) }
        return true
    }

    override fun onInput(input: PageInput): Boolean {
        if (input.type != PASTE) return false
        waiting += { KeyOwners.onInput(input) }
        return true
    }
}

/** For a dialog or a sheet of its own, not one of this module: it hears its keys through the focus, and what is under it is not to hear them. */
@Composable
fun MtOrdinaryKeys() {
    DisposableEffect(Unit) {
        val layer = object : KeyOwner {}
        KeyOwners.push(layer)
        onDispose { KeyOwners.remove(layer) }
    }
}

private val NAMED_KEYS = setOf(
    "ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight", "Home", "End", "PageUp", "PageDown", "Enter", "Escape", "Tab", "Delete", "Backspace",
)
private val COMMAND_CODES = setOf("KeyZ", "KeyA", "Backspace", "Enter", "NumpadEnter")

/** The rest is the browser's, such as Cmd+R. */
private fun isForApp(key: PageKey): Boolean = when {
    key.composing || key.keyCode == IN_COMPOSITION || key.alt -> false
    key.ctrl || key.meta -> key.code in COMMAND_CODES
    else -> key.key in NAMED_KEYS || key.isPrintable
}

/** A character, with nothing held but Shift. */
internal val PageKey.isPrintable: Boolean get() = key.length == 1 && !ctrl && !meta && !alt

/**
 * The keys of a field. In a browser a key reaches it a frame after it is pressed, through the input element behind it,
 * and Compose mixes up characters and Backspace pressed in one frame. So every key [EarlyKey] knows goes to [press] at
 * once; [shown] is what the field shows. The rest, as an input method, goes its usual way, and the keys after it wait
 * until the field has heard it. While not [isOpen] every key is [free]. [command] is asked of a combination the field has
 * no use for.
 */
internal class FieldKeys(
    private val shown: () -> TextFieldValue,
    private val press: (EarlyKey) -> Unit,
    private val isOpen: () -> Boolean = { true },
    private val command: (PageKey) -> Boolean = { false },
    private val free: (PageKey) -> Boolean = { false },
) : KeyOwner {
    /** The field is hearing something of its own: what is pressed meanwhile. */
    private var waiting: MutableList<() -> Unit>? = null
    private var turn = 0

    /** A key was left to the field, and those after it wait until it has heard that one. */
    val isWaiting: Boolean get() = waiting != null

    override fun onKey(key: PageKey): Boolean {
        if (!key.down) return free(key)
        if (key.key in MODIFIERS || key.isPaste()) return false
        val later = waiting
        if (later == null || !isForApp(key) && earlyKeyOf(key) == null) return hear(key)
        // Whoever has the keys by then: one of those before it may close the field.
        later += { KeyOwners.onKey(key) }
        return true
    }

    private fun earlyKeyOf(key: PageKey): EarlyKey? = earlyKeyOf(key, keyPage?.isApple == true)

    private fun hear(key: PageKey): Boolean {
        if (!isOpen()) return free(key)
        val early = earlyKeyOf(key)
        if (early == null) {
            if (command(key)) return true
            giveWay()
            return false
        }
        press(early)
        return true
    }

    /** An on-screen keyboard, a dictation or a tool may type without `keydown`. A taken `keydown` has no input. */
    override fun onInput(input: PageInput): Boolean {
        if (!isOpen()) return false
        val data = input.data.orEmpty().trim { it in LINE_BREAKS }
        val key = when {
            input.type != PASTE && (input.composing || replacesOther()) -> null
            input.type == PASTE || input.type == "insertText" -> if (data.isEmpty()) null else EarlyKey.Text(data)
            input.type == "deleteContentBackward" -> EarlyKey.Backspace
            else -> null
        }
        if (key == null) {
            giveWay()
            return false
        }
        waiting?.add { KeyOwners.onInput(input) } ?: press(key)
        return true
    }

    /**
     * A new text moves the cursor of the input by itself, and Compose, which has not seen the keys, takes it for a move of
     * the user's and puts the next character in a wrong place. The user moves it by the keys only the field hears of.
     */
    override fun onCursor(): Boolean = waiting == null && isOpen()

    override fun onOther() = giveWay()

    /** A correction by the keyboard: it has selected a word of its own in the input. */
    private fun replacesOther(): Boolean {
        val active = keyPage?.active ?: return false
        val selected = active.selection ?: return false
        val field = shown()
        return !selected.collapsed && active.text == field.text &&
            (selected.min != field.selection.min || selected.max != field.selection.max)
    }

    private fun giveWay() {
        val page = keyPage ?: return
        if (!isOpen()) return
        if (waiting == null) waiting = mutableListOf()
        val asked = ++turn
        // The field hears of it with the next frame.
        page.onFrame { page.onFrame { if (asked == turn) flush() } }
    }

    /** Gives at once the keys that wait: the field is about to close. */
    fun flush() {
        val keys = waiting ?: return
        waiting = null
        turn++
        keys.forEach { it() }
    }
}

/** The type of a [PageInput] that is a `paste`. */
internal const val PASTE = "paste"

private val MODIFIERS = setOf("Shift", "Control", "Alt", "Meta", "CapsLock", "Fn")

/** The code of every key an input method is busy with; Safari gives no other sign on the last one. */
private const val IN_COMPOSITION = 229

/** The `paste` follows, and the field takes that. */
private fun PageKey.isPaste(): Boolean = (ctrl || meta) && code == "KeyV"

/** The [Key] Compose knows a key of the page by: the physical one, whatever the layout. */
internal fun composeKeyOf(key: PageKey): Key = KEYS_BY_CODE[key.code] ?: KEYS_BY_CODE[key.key] ?: Key.Unknown

private val LETTER_KEYS = listOf(
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
)
private val DIGIT_KEYS = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
private val NUMPAD_KEYS = listOf(
    Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9,
)
private val KEYS_BY_CODE: Map<String, Key> = mapOf(
    "ArrowUp" to Key.DirectionUp, "ArrowDown" to Key.DirectionDown, "ArrowLeft" to Key.DirectionLeft, "ArrowRight" to Key.DirectionRight,
    "Home" to Key.MoveHome, "End" to Key.MoveEnd, "PageUp" to Key.PageUp, "PageDown" to Key.PageDown,
    "Enter" to Key.Enter, "NumpadEnter" to Key.NumPadEnter, "Escape" to Key.Escape, "Tab" to Key.Tab, "Space" to Key.Spacebar, " " to Key.Spacebar,
    "Delete" to Key.Delete, "Backspace" to Key.Backspace, "BracketLeft" to Key.LeftBracket, "BracketRight" to Key.RightBracket,
    "Slash" to Key.Slash, "Backslash" to Key.Backslash, "Comma" to Key.Comma, "Period" to Key.Period, "Semicolon" to Key.Semicolon,
    "Quote" to Key.Apostrophe, "Backquote" to Key.Grave, "Minus" to Key.Minus, "Equal" to Key.Equals,
    "NumpadAdd" to Key.NumPadAdd, "NumpadSubtract" to Key.NumPadSubtract, "NumpadMultiply" to Key.NumPadMultiply,
    "NumpadDivide" to Key.NumPadDivide, "NumpadDecimal" to Key.NumPadDot,
) + LETTER_KEYS.mapIndexed { index, key -> "Key" + ('A' + index) to key } + DIGIT_KEYS.mapIndexed { index, key -> "Digit$index" to key } +
    NUMPAD_KEYS.mapIndexed { index, key -> "Numpad$index" to key }

/** `null` — the field hears of the key itself. */
private fun earlyKeyOf(event: PageKey, apple: Boolean): EarlyKey? {
    val command = if (apple) event.meta else event.ctrl
    val byWord = if (apple) event.alt else event.ctrl
    val modifiers = listOf(event.ctrl, event.meta, event.alt).count { it }
    return when {
        event.composing || event.keyCode == IN_COMPOSITION -> null
        modifiers == 0 -> plainKeyOf(event)
        modifiers > 1 -> null
        // Either of the two on every platform, as in the shortcuts of the shell.
        event.code == "KeyZ" && !event.alt && !event.shift -> EarlyKey.Undo
        else -> (if (command) commandOf(event) else null) ?: (if (apple && command) lineKeyOf(event) else null) ?: if (byWord) wordKeyOf(event) else null
    }
}

/** Ctrl or Cmd with a key, whatever the layout. */
private fun commandOf(event: PageKey): EarlyKey? = when {
    event.shift -> null
    event.code == "KeyA" -> EarlyKey.Edit(EditAction.SelectAll)
    else -> null
}

/** Cmd on a Mac: to the ends of the line. */
private fun lineKeyOf(event: PageKey): EarlyKey? = when (event.key) {
    "ArrowLeft" -> EarlyKey.Edit(EditAction.Home, event.shift)
    "ArrowRight" -> EarlyKey.Edit(EditAction.End, event.shift)
    "Backspace" -> EarlyKey.Edit(EditAction.EraseToStart)
    else -> null
}

/** Option on a Mac, Ctrl elsewhere. */
private fun wordKeyOf(event: PageKey): EarlyKey? = when (event.key) {
    "ArrowLeft" -> EarlyKey.Edit(EditAction.WordLeft, event.shift)
    "ArrowRight" -> EarlyKey.Edit(EditAction.WordRight, event.shift)
    "Backspace" -> EarlyKey.Edit(EditAction.EraseWord)
    else -> null
}

private fun plainKeyOf(event: PageKey): EarlyKey? = when (event.key) {
    "Escape" -> EarlyKey.Escape
    "Enter" -> EarlyKey.Enter(event.shift, event.repeat)
    "Tab" -> EarlyKey.Tab(event.shift)
    "Backspace" -> EarlyKey.Backspace
    "ArrowUp" -> EarlyKey.Up
    "ArrowDown" -> EarlyKey.Down
    "ArrowLeft" -> EarlyKey.Edit(EditAction.Left, event.shift)
    "ArrowRight" -> EarlyKey.Edit(EditAction.Right, event.shift)
    "Home" -> EarlyKey.Edit(EditAction.Home, event.shift)
    "End" -> EarlyKey.Edit(EditAction.End, event.shift)
    // Shift+Delete cuts.
    "Delete" -> if (event.shift) null else EarlyKey.Edit(EditAction.Delete)
    else -> if (event.key.length == 1) EarlyKey.Text(event.key) else null
}
