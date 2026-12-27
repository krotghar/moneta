package app.moneta.core.designsystem.component

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** A key for a text field, taken before the field hears of it. */
internal sealed interface EarlyKey {
    data class Text(val text: String) : EarlyKey
    data object Backspace : EarlyKey
    data class Enter(val shift: Boolean, val repeat: Boolean = false) : EarlyKey
    data class Tab(val shift: Boolean) : EarlyKey
    data object Escape : EarlyKey
    data object Up : EarlyKey
    data object Down : EarlyKey

    /** Ctrl or Cmd with Z: made by the table and the page, [earlyKeyOf] knows no combinations. */
    data object Undo : EarlyKey

    /** A key that edits the text or moves the cursor in it; [shift] — with the selection. */
    data class Edit(val action: EditAction, val shift: Boolean = false) : EarlyKey
}

internal enum class EditAction { Left, Right, Home, End, Delete, SelectAll, WordLeft, WordRight, EraseWord, EraseToStart }

/** `null` — a combination or a modifier. */
internal fun earlyKeyOf(event: KeyEvent): EarlyKey? {
    if (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed && event.key != Key.Unknown && typedChar(event) == null) return null
    return when (event.key) {
        Key.Escape -> EarlyKey.Escape
        Key.Enter, Key.NumPadEnter -> EarlyKey.Enter(event.isShiftPressed)
        Key.Tab -> EarlyKey.Tab(event.isShiftPressed)
        Key.Backspace -> EarlyKey.Backspace
        Key.DirectionUp -> EarlyKey.Up
        Key.DirectionDown -> EarlyKey.Down
        Key.DirectionLeft -> EarlyKey.Edit(EditAction.Left, event.isShiftPressed)
        Key.DirectionRight -> EarlyKey.Edit(EditAction.Right, event.isShiftPressed)
        Key.MoveHome -> EarlyKey.Edit(EditAction.Home, event.isShiftPressed)
        Key.MoveEnd -> EarlyKey.Edit(EditAction.End, event.isShiftPressed)
        Key.Delete -> if (event.isShiftPressed) null else EarlyKey.Edit(EditAction.Delete)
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
internal fun TextFieldValue.erased(): TextFieldValue =
    without(if (selection.collapsed) text.graphemeStart(selection.min) else selection.min, selection.max)

private fun TextFieldValue.without(start: Int, end: Int) = TextFieldValue(text.removeRange(start, end), TextRange(start))

/** After [key]: the cursor or the selection elsewhere, or a character less. */
internal fun TextFieldValue.edited(key: EarlyKey.Edit): TextFieldValue {
    val caret = selection.end
    val moved = when (key.action) {
        EditAction.Left -> if (selection.collapsed || key.shift) text.graphemeStart(caret) else selection.min
        EditAction.Right -> if (selection.collapsed || key.shift) text.graphemeEnd(caret) else selection.max
        EditAction.Home -> 0
        EditAction.End -> text.length
        EditAction.Delete -> return without(selection.min, if (selection.collapsed) text.graphemeEnd(caret) else selection.max)
        EditAction.SelectAll -> return TextFieldValue(text, TextRange(0, text.length))
        EditAction.WordLeft -> text.wordStart(caret)
        EditAction.WordRight -> text.wordEnd(caret)
        EditAction.EraseWord -> return if (selection.collapsed) without(text.wordStart(caret), caret) else erased()
        EditAction.EraseToStart -> return if (selection.collapsed) without(0, caret) else erased()
    }
    return TextFieldValue(text, if (key.shift) TextRange(selection.start, moved) else TextRange(moved))
}

private fun String.wordStart(from: Int): Int {
    val last = (from - 1 downTo 0).firstOrNull { this[it].isLetterOrDigit() } ?: return 0
    return (last downTo 0).firstOrNull { !this[it].isLetterOrDigit() }?.plus(1) ?: 0
}

private fun String.wordEnd(from: Int): Int {
    val first = (from until length).firstOrNull { this[it].isLetterOrDigit() } ?: return length
    return (first until length).firstOrNull { !this[it].isLetterOrDigit() } ?: length
}

/** What parts copied cells and lines. The input behind a field drops some of them and joins the words or amounts. */
internal const val LINE_BREAKS = "\t\r\n"

private val LineBreaks = Regex("[$LINE_BREAKS]+")

internal fun String.hasBreaks(): Boolean = any { it in LINE_BREAKS }

/** For a field of words in one line. */
internal fun String.inOneLine(): String = replace(LineBreaks, " ")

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

/** What was typed at the cursor of [before] and nothing else; `null` — something else has changed. */
internal fun insertedBetween(before: TextFieldValue, after: TextFieldValue): String? {
    val start = before.selection.min
    val caret = after.selection.end
    if (!after.selection.collapsed || caret <= start) return null
    if (after.text == before.text && !isTypedOver(before, after)) return null
    return after.text.substring(start, caret).takeIf { before.typed(it).text == after.text }
}

/** The character of a selected text of one character was typed over it: only the selection tells. */
internal fun isTypedOver(before: TextFieldValue, after: TextFieldValue): Boolean =
    !capturesPageKeys && before.text.length == 1 && before.text == after.text &&
        before.selection == TextRange(0, 1) && after.selection == TextRange(1)

/** Cells or lines pasted between two states of a field; `null` — none. */
internal fun breaksBetween(before: TextFieldValue, after: TextFieldValue): String? {
    if (!after.text.hasBreaks()) return null
    val start = before.selection.min
    val caret = after.selection.end
    val pasted = if (!before.selection.collapsed && caret > start) after.text.substring(start, caret) else (keyBetween(before, after) as? EarlyKey.Text)?.text
    return pasted?.takeIf { it.hasBreaks() }
}

/**
 * [next] is what the input of a field says after a change that has not come from [capturePageKeys]: a paste, the cursor,
 * an on-screen keyboard. [shown] is what the field shows, [composed] is what the input was last given. The two differ
 * for a frame after a taken key, and then only what is new in [next] counts: its text is an old one.
 */
internal fun changeOf(shown: TextFieldValue, composed: TextFieldValue, next: TextFieldValue): TextFieldValue =
    if (shown.text == composed.text && shown.selection == composed.selection) {
        next
    } else {
        when (val key = keyBetween(composed, next)) {
            is EarlyKey.Text -> shown.typed(key.text)
            EarlyKey.Backspace -> shown.erased()
            else -> if (next.selection == composed.selection) shown else shown.copy(selection = next.selection.movedTo(composed.text, shown.text))
        }
    }

/** The same place in [to], a text that has gone on from [from]: counted from the unchanged end of it. */
private fun TextRange.movedTo(from: String, to: String): TextRange {
    val same = from.commonPrefixWith(to).length
    fun moved(offset: Int) = if (offset <= same && offset < from.length) offset else (to.length - (from.length - offset)).coerceIn(0, to.length)
    return TextRange(moved(start), moved(end))
}
