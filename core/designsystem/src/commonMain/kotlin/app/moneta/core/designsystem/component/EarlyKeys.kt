package app.moneta.core.designsystem.component

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** A key pressed for a text field that is opening and cannot take it yet. Kept in order and given to the field later. */
internal sealed interface EarlyKey {
    data class Text(val text: String) : EarlyKey
    data object Backspace : EarlyKey
    data class Enter(val shift: Boolean) : EarlyKey
    data class Tab(val shift: Boolean) : EarlyKey
    data object Escape : EarlyKey
    data object Up : EarlyKey
    data object Down : EarlyKey
}

/** `null` — not a key to keep: a combination, a modifier, another arrow. */
internal fun earlyKeyOf(event: KeyEvent): EarlyKey? {
    if (event.isCtrlPressed || event.isMetaPressed) return null
    return when (event.key) {
        Key.Escape -> EarlyKey.Escape
        Key.Enter, Key.NumPadEnter -> EarlyKey.Enter(event.isShiftPressed)
        Key.Tab -> EarlyKey.Tab(event.isShiftPressed)
        Key.Backspace -> EarlyKey.Backspace
        Key.DirectionUp -> EarlyKey.Up
        Key.DirectionDown -> EarlyKey.Down
        else -> typedChar(event)?.let { EarlyKey.Text(it.toString()) }
    }
}

/** The character a key types; `null` for keys and combinations that type none. */
private fun typedChar(event: KeyEvent): Char? {
    val code = event.utf16CodePoint
    // Control characters, the private area macOS gives to arrows and function keys, «no character».
    if (code < 32 || code == 127 || code in 0xE000..0xF8FF || code >= 0xFFFF) return null
    return code.toChar()
}

/** [text] typed at the cursor, over the selection if there is one. */
internal fun TextFieldValue.typed(text: String): TextFieldValue =
    TextFieldValue(this.text.replaceRange(selection.min, selection.max, text), TextRange(selection.min + text.length))

/** Backspace: the selection, or the character before the cursor. */
internal fun TextFieldValue.erased(): TextFieldValue {
    val start = if (selection.collapsed) (selection.min - 1).coerceAtLeast(0) else selection.min
    return TextFieldValue(text.removeRange(start, selection.max), TextRange(start))
}

/**
 * What was typed between two states of an input; `null` — only the cursor moved. The selection of [before] may be out of
 * date in a browser, so of the two readings of a longer text the one with fewer characters typed is taken.
 */
internal fun keyBetween(before: TextFieldValue, after: TextFieldValue): EarlyKey? {
    if (before.text == after.text) return null
    val caret = after.selection.end
    val tail = after.text.length - caret
    val unchanged = before.text.commonPrefixWith(after.text).length.coerceAtMost(minOf(caret, (before.text.length - tail).coerceAtLeast(0)))
    val inserted = after.text.substring(unchanged, caret)
    val overSelection = if (caret > before.selection.min) after.text.substring(before.selection.min, caret) else ""
    return when {
        inserted.isNotEmpty() -> EarlyKey.Text(if (overSelection.isNotEmpty() && overSelection.length < inserted.length) overSelection else inserted)
        !before.selection.collapsed && overSelection.isNotEmpty() -> EarlyKey.Text(overSelection)
        else -> EarlyKey.Backspace
    }
}

/**
 * In a browser a field that has the focus still waits for the input element behind it, and characters pressed meanwhile
 * go nowhere. Until [isReady] accepts the text of that new element, every key [EarlyKey] knows is taken from the page
 * and given to [onKey]. Returns what stops it. Elsewhere the keys come as ordinary events, and nothing is done.
 */
internal expect fun capturePageKeys(isReady: (inputText: String) -> Boolean, onKey: (EarlyKey) -> Unit): () -> Unit
