package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** An element of the page with the focus; equal to another one when it is the same element. */
internal interface PageElement {
    /** `null` — not an input. */
    val text: String?
    val selection: TextRange?
}

/** `keydown`. */
internal data class PageKey(
    val key: String,
    val code: String = "",
    val keyCode: Int = 0,
    val shift: Boolean = false,
    val ctrl: Boolean = false,
    val meta: Boolean = false,
    val alt: Boolean = false,
    val composing: Boolean = false,
)

/** `beforeinput` of [type], or a `paste`. */
internal data class PageInput(val type: String, val data: String? = null, val composing: Boolean = false)

/** The browser's page around Compose: a key is known here a frame before Compose hears of it. */
internal interface KeyPage {
    val active: PageElement?
    val isApple: Boolean

    /**
     * Before Compose hears them. [onKey] and [onInput] return `true` when they took the event: the page is not to hear of
     * it, nor of the release of the key. [onCursor] does so for a move of the cursor in the input. [onOther] — an input
     * method is at work. Returns what forgets them.
     */
    fun listen(onKey: (PageKey) -> Boolean, onInput: (PageInput) -> Boolean, onCursor: () -> Boolean, onOther: () -> Unit): () -> Unit

    fun onFrame(action: () -> Unit)
}

/** `null` where the keys come as ordinary events. */
internal expect fun platformKeyPage(): KeyPage?

/** A test puts its own here. */
internal var keyPage: KeyPage? = platformKeyPage()

/**
 * [capturePageKeys] gives every character. An ordinary event is no source of them there: the code of F5 or of a dead key
 * in it is that of a letter.
 */
internal val capturesPageKeys: Boolean get() = keyPage != null

internal interface PageCapture {
    /** A key was left to the field, and those after it wait until it has heard that one. */
    val isWaiting: Boolean

    /** Gives at once the keys that wait: the field is about to close. */
    fun flush()

    fun stop()

    object None : PageCapture {
        override val isWaiting: Boolean get() = false
        override fun flush() = Unit
        override fun stop() = Unit
    }
}

/**
 * In a browser a key reaches a field a frame after it is pressed, through the input element behind the field. That is too
 * late when the fields change meanwhile, and Compose mixes up characters and Backspace pressed in one frame. So every
 * key [EarlyKey] knows is taken from the page at once and given to [onKey], until [PageCapture.stop]. [isOurs] — the
 * field has the focus or is about to get it, whatever input the page has now; [shown] is what the field shows. The keys of a
 * field under a menu are not taken. The rest, as the combinations and an input method, goes its
 * usual way, and the keys after it wait until the field has heard it. Elsewhere nothing is done.
 */
internal fun capturePageKeys(isOurs: () -> Boolean, shown: () -> TextFieldValue, onKey: (EarlyKey) -> Unit): PageCapture =
    keyPage?.let { CapturedKeys(it, isOurs, shown, onKey) } ?: PageCapture.None

/** The fields that take keys and what lies over them, the one opened last at the end: the keys are its. */
private val captures = mutableListOf<Any>()

/** For a dialog or a menu: a field under it keeps the focus, but not the keys. They go their usual way. */
@Composable
internal fun HoldPageKeys() {
    DisposableEffect(Unit) {
        val hold = Any()
        captures += hold
        onDispose { captures -= hold }
    }
}

private class CapturedKeys(
    private val page: KeyPage,
    private val hasFocus: () -> Boolean,
    private val shown: () -> TextFieldValue,
    private val onKey: (EarlyKey) -> Unit,
) : PageCapture {
    /** The field is hearing something of its own: what is pressed meanwhile. */
    private var waiting: MutableList<EarlyKey>? = null
    private var turn = 0
    override val isWaiting: Boolean get() = waiting != null
    private val forget = page.listen(::hearKey, ::hearInput, ::isStrayCursor, ::giveWay)

    init {
        captures += this
    }

    private fun isOurs(): Boolean = captures.lastOrNull() === this && hasFocus()

    private fun hearKey(event: PageKey): Boolean {
        if (event.key in MODIFIERS || event.isPaste()) return false
        val key = earlyKeyOf(event, page.isApple)
        if (key == null) giveWay()
        return key != null && take(key)
    }

    /** An on-screen keyboard, a dictation or a tool may type without `keydown`. A taken `keydown` has no input. */
    private fun hearInput(event: PageInput): Boolean {
        val data = event.data.orEmpty().trim { it in LINE_BREAKS }
        val key = when {
            event.type != PASTE && (event.composing || replacesOther()) -> null
            event.type == PASTE || event.type == "insertText" -> if (data.isEmpty()) null else EarlyKey.Text(data)
            event.type == "deleteContentBackward" -> EarlyKey.Backspace
            else -> null
        }
        if (key == null) giveWay()
        return key != null && take(key)
    }

    /**
     * A new text moves the cursor of the input by itself, and Compose, which has not seen the keys, takes it for a move of
     * the user's and puts the next character in a wrong place. The user moves it by the keys only the field hears of.
     */
    private fun isStrayCursor(): Boolean = waiting == null && isOurs()

    /** A correction by the keyboard: it has selected a word of its own in the input. */
    private fun replacesOther(): Boolean {
        val active = page.active ?: return false
        val selected = active.selection ?: return false
        val field = shown()
        return !selected.collapsed && active.text == field.text &&
            (selected.min != field.selection.min || selected.max != field.selection.max)
    }

    private fun take(key: EarlyKey): Boolean {
        if (!isOurs()) return false
        waiting?.add(key) ?: onKey(key)
        return true
    }

    private fun giveWay() {
        if (!isOurs()) return
        if (waiting == null) waiting = mutableListOf()
        val asked = ++turn
        // The field hears of it with the next frame.
        page.onFrame { page.onFrame { if (asked == turn) flush() } }
    }

    override fun flush() {
        val keys = waiting ?: return
        waiting = null
        turn++
        // A key that ends the field leaves the rest to the next one: it is the business of [onKey].
        keys.forEach(onKey)
    }

    override fun stop() {
        turn++
        captures -= this
        forget()
    }
}

/** The type of a [PageInput] that is a `paste`. */
internal const val PASTE = "paste"

private val MODIFIERS = setOf("Shift", "Control", "Alt", "Meta", "CapsLock", "Fn")

/** The code of every key an input method is busy with; Safari gives no other sign on the last one. */
private const val IN_COMPOSITION = 229

/** The `paste` follows, and the field takes that. */
private fun PageKey.isPaste(): Boolean = (ctrl || meta) && code == "KeyV"

/** `null` — the field hears of the key itself. */
private fun earlyKeyOf(event: PageKey, apple: Boolean): EarlyKey? {
    val command = if (apple) event.meta else event.ctrl
    val byWord = if (apple) event.alt else event.ctrl
    val modifiers = listOf(event.ctrl, event.meta, event.alt).count { it }
    return when {
        event.composing || event.keyCode == IN_COMPOSITION -> null
        modifiers == 0 -> plainKeyOf(event)
        modifiers > 1 -> null
        else -> (if (command) commandOf(event) else null) ?: (if (apple && command) lineKeyOf(event) else null) ?: if (byWord) wordKeyOf(event) else null
    }
}

/** Ctrl or Cmd with a key, whatever the layout. */
private fun commandOf(event: PageKey): EarlyKey? = when {
    event.shift -> null
    event.code == "KeyA" -> EarlyKey.Edit(EditAction.SelectAll)
    event.code == "KeyZ" -> EarlyKey.Undo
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
    "Enter" -> EarlyKey.Enter(event.shift)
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
