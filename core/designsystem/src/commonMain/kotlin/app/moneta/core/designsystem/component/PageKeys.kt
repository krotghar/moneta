package app.moneta.core.designsystem.component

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
    /** Gives at once the keys that wait: the field is about to close. */
    fun flush()

    fun stop()

    object None : PageCapture {
        override fun flush() = Unit
        override fun stop() = Unit
    }
}

/**
 * In a browser a key reaches a field a frame after it is pressed, through the input element behind the field. That is too
 * late when the fields change meanwhile, and Compose mixes up characters and Backspace pressed in one frame. So every
 * key [EarlyKey] knows is taken from the page at once and given to [onKey], until [PageCapture.stop]. [isReady] tells by
 * its text that the focused input is the one of this field, [shown] is what the field shows. The keys pressed in another
 * input are not taken, nor are those of a field under a menu. The rest, as the combinations and an input method, goes its
 * usual way, and the keys after it wait until the field has heard it. Elsewhere nothing is done.
 */
internal fun capturePageKeys(isReady: (inputText: String) -> Boolean, shown: () -> TextFieldValue, onKey: (EarlyKey) -> Unit): PageCapture =
    keyPage?.let { CapturedKeys(it, isReady, shown, onKey) } ?: PageCapture.None

/** The fields that take keys, the one opened last at the end: the keys are its. */
private val captures = mutableListOf<CapturedKeys>()

private class CapturedKeys(
    private val page: KeyPage,
    private val isReady: (String) -> Boolean,
    private val shown: () -> TextFieldValue,
    private val onKey: (EarlyKey) -> Unit,
) : PageCapture {
    private val before = page.active

    /** The element behind the field; `null` until it is there. */
    private var input: PageElement? = null

    /** The field is hearing something of its own: what is pressed meanwhile. */
    private var waiting: MutableList<EarlyKey>? = null
    private var turn = 0
    private var stopped = false
    private val forget = page.listen(::hearKey, ::hearInput, ::isStrayCursor, ::giveWay)

    init {
        captures += this
        watch()
    }

    /** The element is known before another one can have the focus: the first key may come long after. */
    private fun watch(): Unit = page.onFrame {
        if (!stopped && !isKnown()) watch()
    }

    private fun isKnown(): Boolean {
        val active = page.active
        if (input == null && active != before && active?.text?.let(isReady) == true) input = active
        return input != null
    }

    /** Whether a key pressed now is for this field. */
    private fun isOurs(): Boolean {
        if (captures.lastOrNull() !== this) return false
        val active = page.active
        return if (isKnown()) active == input else active == before || active?.text == null
    }

    private fun hearKey(event: PageKey): Boolean {
        if (event.key in MODIFIERS || event.isPaste()) return false
        val key = earlyKeyOf(event, page.isApple)
        // A field on the page hears Ctrl+Z itself: in a changed text that is its own undo.
        val own = key == null || key == EarlyKey.Undo && isKnown()
        if (own) giveWay()
        return !own && key != null && take(key)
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
        if (!isOurs() || input == null) return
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
        stopped = true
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
private fun earlyKeyOf(event: PageKey, apple: Boolean): EarlyKey? = when {
    event.composing || event.keyCode == IN_COMPOSITION || event.alt -> null
    event.ctrl || event.meta -> if ((if (apple) event.meta && !event.ctrl else event.ctrl && !event.meta) && !event.shift) commandOf(event.code) else null
    else -> plainKeyOf(event)
}

/** Ctrl or Cmd with the key of [code], whatever the layout. */
private fun commandOf(code: String): EarlyKey? = when (code) {
    "KeyA" -> EarlyKey.Edit(EditAction.SelectAll)
    "KeyZ" -> EarlyKey.Undo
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
