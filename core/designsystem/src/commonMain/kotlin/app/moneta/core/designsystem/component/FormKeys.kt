package app.moneta.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** What a key means to the open [MtCardForm], whichever of its fields has the focus. */
internal class FormKeys(private val guard: MtLeaveGuard, private val state: MtFormState, private val focus: FocusManager) {
    var idle = false
    var dismiss: () -> Unit = {}
    var passUndo: () -> Unit = {}

    val asking: Boolean get() = guard.asksAbout(state)

    /** A question in a dialog has no «Сохранить», and its keys save nothing. */
    fun save() {
        if (!(asking && state.asksInDialog)) guard.save()
    }

    fun enter(shift: Boolean) {
        if (shift || idle && !state.isTouched && !asking) return
        save()
    }

    /** `true` — what is being written is meant, not the text of a field. */
    fun undo(): Boolean = guard.saving.also { if (it) passUndo() }

    /** The field or the button with the focus, if it takes its keys itself. */
    private var own: KeyOwner? = null
    private var hasFocus = false
    private val texts = mutableSetOf<FieldText>()

    fun add(text: FieldText) {
        texts += text
    }

    fun remove(text: FieldText) {
        texts -= text
        settled(text)
    }

    /**
     * Keys kept for a menu are given back between a composition and its layout, and a text field with a new text not laid
     * out yet fails when it gets the focus.
     */
    fun move(back: Boolean) {
        texts.forEach(FieldText::layOut)
        focus.moveFocus(if (back) FocusDirection.Previous else FocusDirection.Next)
    }

    private val rest = FormButtonKeys(this, act = null)

    /**
     * The focus has come to [owner] or has left it. While it is in the form at all, some part of the form has the keys: one
     * gone the usual way arrives with a frame, after those pressed later.
     */
    fun focused(owner: KeyOwner, isFocused: Boolean) {
        if (!isFocused) (owner as? FieldKeys)?.flush()
        if (isFocused) own = owner else if (own === owner) own = null else return
        follow(owner)
    }

    fun focusIn(isIn: Boolean) {
        hasFocus = isIn
        follow(rest)
    }

    private fun follow(changed: KeyOwner) {
        val next = own ?: rest.takeIf { hasFocus }
        if (next == null || !capturesPageKeys || isTouch) {
            KeyOwners.release(changed)
            KeyOwners.release(rest)
        } else {
            KeyOwners.setBase(next)
        }
    }

    /** The keyboard on the screen types through the input of the field. */
    var isTouch = false

    fun leave() {
        own?.let(KeyOwners::release)
        KeyOwners.release(rest)
    }

    fun touched(field: Any) {
        state.touched += field
    }

    fun settled(field: Any) {
        state.touched -= field
    }
}

/** `null` — not in a form: the keys of a field come to it the usual way. */
internal val LocalFormKeys = staticCompositionLocalOf<FormKeys?> { null }

private val PageKey.isSave: Boolean get() = key == "Enter" && (ctrl || meta) && !alt

/**
 * What a text field of a form holds. It changes with the key itself, while [given], the text of the caller, may be some
 * frames behind.
 */
internal class FieldText(text: String) {
    /** The cursor of a field opened with a text in it stands after the text. */
    var held by mutableStateOf(textWithCursorAfter(text))

    /** What the field was last composed with. */
    var composed = held

    /** The text of the last composition and of the last layout. */
    var drawn = text
    var laidOut = text
    private var remeasurement: Remeasurement? = null
    val measured = object : RemeasurementModifier {
        override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
            this@FieldText.remeasurement = remeasurement
        }
    }

    fun layOut() {
        if (laidOut != drawn) remeasurement?.forceRemeasure()
    }

    /** The field has said something that is not to be taken, and is brought back to [held]. */
    var turn by mutableIntStateOf(0)

    /** Changes of the text by the user. */
    var changes by mutableIntStateOf(0)
        private set

    /** Told to the caller lately: such a text coming back is a late one, not a new one. */
    private val told = mutableSetOf<String>()
    private val undo = ArrayDeque<TextFieldValue>()
    private var typing = false

    fun shown(given: String): TextFieldValue = if (given == held.text || capturesPageKeys && given in told) held else textWithCursorAfter(given)

    /** [next] is on the screen: from now on it is what the keys change. */
    fun compose(next: TextFieldValue) {
        composed = next
        if (next.text != held.text) take(next)
    }

    /** The caller has had time to answer: [given] is what it wants. */
    fun settle(given: String) {
        told.clear()
        if (given != held.text) take(textWithCursorAfter(given))
    }

    private fun take(next: TextFieldValue) {
        told.clear()
        undo.clear()
        typing = false
        held = next
    }

    /** `true` — the text is another one. [isTyped] — a character after characters: one step back undoes them together. */
    fun change(next: TextFieldValue, isTyped: Boolean = false): Boolean {
        val before = held
        held = next
        if (next.text == before.text) {
            typing = false
            return false
        }
        if (!isTyped || !typing) undo.addLast(before)
        typing = isTyped
        told += before.text
        changes++
        return true
    }

    fun undone(): Boolean {
        val back = undo.removeLastOrNull() ?: return false
        typing = false
        told += held.text
        held = back
        changes++
        return true
    }
}

private fun textWithCursorAfter(text: String) = TextFieldValue(text, TextRange(text.length))

/** The keys of a text field of [form]. [onText] is told of every change at once. */
internal class FormTextKeys(
    private val form: FormKeys,
    private val text: FieldText,
    private val onText: (String) -> Unit,
) {
    val owner: FieldKeys = FieldKeys({ text.held }, ::press, command = ::command)

    /** What waits for the field to hear of a key before is to be saved too. */
    private fun command(key: PageKey): Boolean {
        if (!key.isSave) return false
        owner.flush()
        if (!key.repeat) form.save()
        return true
    }

    fun change(next: TextFieldValue, isTyped: Boolean = false) {
        if (text.change(next, isTyped)) tell()
    }

    private fun tell() {
        form.touched(text)
        onText(text.held.text)
    }

    private fun press(key: EarlyKey) {
        // The question is on the screen or about to be: only its own keys are for it.
        if (form.asking && key !is EarlyKey.Enter && key != EarlyKey.Escape) return
        when (key) {
            is EarlyKey.Text -> change(text.held.typed(key.text.inOneLine()), isTyped = key.text.length == 1)
            EarlyKey.Backspace -> change(text.held.erased())
            is EarlyKey.Edit -> change(text.held.edited(key))
            EarlyKey.Up -> change(text.held.edited(EarlyKey.Edit(EditAction.Home)))
            EarlyKey.Down -> change(text.held.edited(EarlyKey.Edit(EditAction.End)))
            is EarlyKey.Tab -> form.move(back = key.shift)
            // Held since before the form opened, it must not save what the user has not seen.
            is EarlyKey.Enter -> if (!key.repeat) form.enter(key.shift)
            EarlyKey.Escape -> form.dismiss()
            EarlyKey.Undo -> if (!form.undo() && text.undone()) tell()
        }
    }
}

/** The keys of a chip, a switch or a button of [form]. [act] `null` — Space and Enter find their way themselves. */
private class FormButtonKeys(private val form: FormKeys, private val act: (() -> Unit)?) : KeyOwner {
    private var passed: String? = null

    override fun onKey(key: PageKey): Boolean {
        // The release of a key taken here: to the button it would be a press of its own.
        if (!key.down) return key.key != passed
        // A repeat of a held Enter saves nothing: not the form, and not through Compose, which cannot tell a repeat.
        if (act == null && key.key == "Enter" && key.repeat) return true
        passed = null
        if (key.composing || key.alt) return false
        when {
            key.isSave -> if (!key.repeat) form.save()
            key.ctrl || key.meta -> return key.code == "KeyZ" && !key.shift && form.undo()
            key.key == "Escape" -> form.dismiss()
            key.key == "Tab" -> form.move(back = key.shift)
            act == null -> {
                passed = key.key
                return false
            }
            form.asking -> if (key.key == "Enter" && !key.repeat) form.save()
            key.key == "Enter" || key.key == " " -> if (!key.repeat) act.invoke()
            else -> return false
        }
        return true
    }
}

/**
 * For a button of one's own in [MtCardForm], before its `clickable`: [onAct] is what Space and Enter do. A key pressed right
 * after such a button is then never ahead of it. Does nothing outside a form.
 */
@Composable
fun Modifier.mtFormButton(onAct: () -> Unit): Modifier {
    val form = LocalFormKeys.current
    val act by rememberUpdatedState(onAct)
    if (form == null) return this
    val owner = remember(form) { FormButtonKeys(form) { act() } }
    return ownsKeys(form, owner)
}

/** While what follows has the focus, the keys of the page are for [owner]. */
@Composable
internal fun Modifier.ownsKeys(form: FormKeys, owner: KeyOwner, onFocus: (Boolean) -> Unit = {}): Modifier {
    DisposableEffect(form, owner) { onDispose { form.focused(owner, false) } }
    return onFocusChanged {
        onFocus(it.isFocused)
        form.focused(owner, it.isFocused)
    }
}
