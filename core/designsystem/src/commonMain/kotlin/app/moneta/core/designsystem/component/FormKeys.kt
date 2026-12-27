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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** What a key means to the open [MtCardForm], whichever of its fields has the focus. */
internal class FormKeys(private val guard: MtLeaveGuard, private val state: MtFormState) {
    var idle = false
    var dismiss: () -> Unit = {}
    var passUndo: () -> Unit = {}

    val asking: Boolean get() = guard.asksAbout(state)

    fun save() = guard.save()

    fun enter(shift: Boolean) {
        if (shift || idle && !state.isTouched && !asking) return
        save()
    }

    /** `true` — what is being written is meant, not the text of a field. */
    fun undo(): Boolean = guard.saving.also { if (it) passUndo() }

    fun touched(field: Any) {
        state.touched += field
    }

    fun settled(field: Any) {
        state.touched -= field
    }
}

/** `null` — not in a form: the keys of a field come to it the usual way. */
internal val LocalFormKeys = staticCompositionLocalOf<FormKeys?> { null }

private fun FocusManager.move(back: Boolean) {
    moveFocus(if (back) FocusDirection.Previous else FocusDirection.Next)
}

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

    /** The field has said something that is not to be taken, and is brought back to [held]. */
    var turn by mutableIntStateOf(0)

    /** Told to the caller lately: such a text coming back is a late one, not a new one. */
    private val told = mutableSetOf<String>()
    private val undo = ArrayDeque<TextFieldValue>()
    private var typing = false

    fun shown(given: String): TextFieldValue = if (given == held.text || given in told) held else textWithCursorAfter(given)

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
        return true
    }

    fun undone(): Boolean {
        val back = undo.removeLastOrNull() ?: return false
        typing = false
        told += held.text
        held = back
        return true
    }
}

private fun textWithCursorAfter(text: String) = TextFieldValue(text, TextRange(text.length))

/** The keys of a text field of [form]. [onText] is told of every change at once. */
internal class FormTextKeys(
    private val form: FormKeys,
    private val text: FieldText,
    private val focus: FocusManager,
    private val onText: (String) -> Unit,
) {
    val owner = FieldKeys({ text.held }, ::press, command = { key -> key.isSave.also { if (it) form.save() } })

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
            is EarlyKey.Tab -> focus.move(back = key.shift)
            is EarlyKey.Enter -> form.enter(key.shift)
            EarlyKey.Escape -> form.dismiss()
            EarlyKey.Undo -> if (!form.undo() && text.undone()) tell()
        }
    }
}

/** The keys of a chip, a switch or a button of [form]: a text field left a moment ago has nobody after it otherwise. */
private class FormButtonKeys(private val form: FormKeys, private val focus: FocusManager, private val act: () -> Unit) : KeyOwner {
    override fun onKey(key: PageKey): Boolean {
        // The release of a key taken here: to the button it would be a press of its own.
        if (!key.down) return true
        if (key.composing || key.alt) return false
        when {
            key.isSave -> form.save()
            key.ctrl || key.meta -> return key.code == "KeyZ" && !key.shift && form.undo()
            key.key == "Escape" -> form.dismiss()
            form.asking -> if (key.key == "Enter") form.save()
            key.key == "Tab" -> focus.move(back = key.shift)
            key.key == "Enter" || key.key == " " -> if (!key.repeat) act()
            else -> return false
        }
        return true
    }
}

/** Before the `clickable` of a chip, a switch or a button of a form: [onAct] is what its Space and Enter do. */
@Composable
internal fun Modifier.formButton(onAct: () -> Unit): Modifier {
    val form = LocalFormKeys.current
    val focus = LocalFocusManager.current
    val act by rememberUpdatedState(onAct)
    if (form == null) return this
    val owner = remember(form, focus) { FormButtonKeys(form, focus) { act() } }
    return ownsKeys(owner)
}

/** While what follows has the focus, the keys of the page are for [owner]. Not under a finger. */
@Composable
internal fun Modifier.ownsKeys(owner: KeyOwner, onFocus: (Boolean) -> Unit = {}): Modifier {
    val captures = capturesPageKeys && !LocalTouchInput.current
    val current by rememberUpdatedState(captures)
    DisposableEffect(owner) { onDispose { KeyOwners.release(owner) } }
    return onFocusChanged {
        onFocus(it.isFocused)
        if (it.isFocused && current) KeyOwners.setBase(owner) else KeyOwners.release(owner)
    }
}
