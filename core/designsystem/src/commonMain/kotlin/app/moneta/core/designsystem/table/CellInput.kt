package app.moneta.core.designsystem.table

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import app.moneta.core.designsystem.component.EarlyKey
import app.moneta.core.designsystem.component.LINE_BREAKS
import app.moneta.core.designsystem.component.breaksBetween
import app.moneta.core.designsystem.component.changeOf
import app.moneta.core.designsystem.component.edited
import app.moneta.core.designsystem.component.erased
import app.moneta.core.designsystem.component.hasBreaks
import app.moneta.core.designsystem.component.inOneLine
import app.moneta.core.designsystem.component.insertedBetween
import app.moneta.core.designsystem.component.isTypedOver
import app.moneta.core.designsystem.component.keyBetween
import app.moneta.core.designsystem.component.typed

/**
 * How a cell is edited. Asked of its row once, when the cell opens, and kept until it closes, whatever comes to the row
 * meanwhile.
 */
@Immutable
class MtCellEdit(
    val initial: String,
    /** For the screen reader. */
    val description: String,
    /** Called only for a text the user has changed; `false` — not accepted, the cell stays open with a red frame. */
    val onCommit: (String) -> Boolean,
    val keyboardType: KeyboardType = KeyboardType.Text,
    /** A number: aligned to the end, and a paste of several cells or lines is refused. In a text a space parts them. */
    val end: Boolean = false,
    /** Up and Down write and move, as Enter does. */
    val arrowsMove: Boolean = false,
    /** The text of a refused paste; `null` — the user has gone on and the refusal is over. */
    val onRefused: (String?) -> Unit = {},
    /** Once for every opening, however it ends, with the last text: of a refused paste, if it ended so. */
    val onClose: (MtCellOutcome, String) -> Unit = { _, _ -> },
)

/** [Cancelled] — by Esc or by the caller. [NotWritten] — typed, but not accepted or left without its row. */
enum class MtCellOutcome { Written, Unchanged, Cancelled, NotWritten }

private const val MESSAGE_LENGTH = 40

/** The last text of a cell for a message: in one line and not too long. */
fun cellTextInMessage(text: String): String {
    val line = text.trim { it in LINE_BREAKS }.inOneLine()
    return if (line.length <= MESSAGE_LENGTH) line else line.take(MESSAGE_LENGTH) + "\u2026"
}

internal enum class CellMove { None, Down, Up, Next, Previous }

/** The cell in edit. [edit] is one for every opening. */
@Immutable
internal data class OpenCell<K : Any>(
    val cell: MtCell<K>,
    val edit: MtCellEdit,
    val value: TextFieldValue,
    /** The user has typed, or placed the cursor. Until then the first character replaces the whole text. */
    val touched: Boolean,
    /** The text was not accepted, and has not been changed since. */
    val rejected: Boolean = false,
    /** Several amounts pasted at once: the cell is not left until the user has gone on. */
    val refused: String? = null,
    /** What Ctrl/Cmd+Z goes back to, the last at the end. */
    val past: List<TextFieldValue> = emptyList(),
    val step: CellStep? = null,
)

internal enum class CellStep { Typing, Erasing }

/** What the model asks of the table: always of its latest rows. */
internal interface CellTable<K : Any> {
    /** `null` — no such cell, or it cannot be edited. */
    fun editOf(cell: MtCell<K>): MtCellEdit?

    fun next(from: MtCell<K>, move: CellMove): MtCell<K>?
}

/**
 * What is typed into a table. Every event is applied at once and in its turn, with the move to the next cell and the
 * write: the text is right here, and a field only shows it.
 */
internal class CellInput<K : Any>(private val table: CellTable<K>) {
    var open by mutableStateOf<OpenCell<K>?>(null)
        private set

    /** The cells written, by what their rows held then: until a row shows the new text, typing the old one is a change. */
    private val written = mutableMapOf<MtCell<K>, String>()

    /** The write of the open cell is on: what its listener asks of the table comes after it. */
    private var writing = false
    private var asked: (() -> Unit)? = null

    /** Ends what is open and opens [cell]; [typed] replaces its text. */
    fun open(cell: MtCell<K>, typed: String = "") {
        if (writing) {
            asked = { open(cell, typed) }
            return
        }
        end()
        // The listener of the closed cell has opened another one.
        if (open != null) end()
        val edit = table.editOf(cell) ?: return
        if (written[cell] != edit.initial) written -= cell
        val whole = TextFieldValue(edit.initial, TextRange(0, edit.initial.length))
        open = if (typed.isEmpty()) {
            OpenCell(cell, edit, whole, touched = false)
        } else {
            OpenCell(cell, edit, TextFieldValue(typed, TextRange(typed.length)), touched = true, past = listOf(whole), step = CellStep.Typing)
        }
    }

    /** `false` — the key is not for a cell: Ctrl/Cmd+Z without a change of its own. */
    fun press(key: EarlyKey): Boolean {
        val now = open ?: return key != EarlyKey.Undo
        if (writing) return true
        when (key) {
            is EarlyKey.Text -> insert(key.text)
            EarlyKey.Backspace -> put(over(now).erased(), CellStep.Erasing)
            is EarlyKey.Edit -> now.value.edited(key).let { if (it.text == now.value.text) moveCursor(it) else put(it, CellStep.Erasing) }
            is EarlyKey.Enter -> finish(if (key.shift) CellMove.Up else CellMove.Down)
            is EarlyKey.Tab -> finish(if (key.shift) CellMove.Previous else CellMove.Next)
            EarlyKey.Up -> if (now.edit.arrowsMove) finish(CellMove.Up)
            EarlyKey.Down -> if (now.edit.arrowsMove) finish(CellMove.Down)
            EarlyKey.Escape -> cancel()
            EarlyKey.Undo -> return undo(now)
        }
        return true
    }

    /**
     * The field has made a change itself: a character on the desktop, an on-screen keyboard, an input method. [before] is
     * what it held: maybe not the last text of the cell yet, and then only what is new counts. [late] — it was the text of
     * a cell that is closed by now: characters typed at its cursor are for this one, a late correction of it is for nobody.
     */
    fun hear(before: TextFieldValue, next: TextFieldValue, late: Boolean = false) {
        val now = open ?: return
        if (late) {
            // The end of a word that was being composed is the word's, however little it adds.
            if (before.composition == null || next.composition != null) insertedBetween(before, next)?.let(::insert)
            return
        }
        breaksBetween(before, next)?.let { return insert(it) }
        val key = keyBetween(before, next)
        val inStep = now.value.text == before.text && now.value.selection == before.selection
        when {
            // The same character over the only one there was, or the field dropping its selection as the focus goes: the
            // next character goes after it, and nothing has been changed yet.
            key == null && inStep && !now.touched && isTypedOver(before, next) -> moveCursor(next)
            key == null -> if (inStep || next.selection != before.selection) {
                open = now.copy(value = changeOf(now.value, before, next), step = null)
            }
            now.touched -> put(changeOf(now.value, before, next), if (key is EarlyKey.Text) CellStep.Typing else CellStep.Erasing)
            key !is EarlyKey.Text -> put(TextFieldValue(), CellStep.Erasing)
            // As it is, with the word an input method is still composing: into an empty text or over a selected one.
            inStep && (before.text.isEmpty() || !before.selection.collapsed) -> put(next, CellStep.Typing)
            else -> insert(key.text)
        }
    }

    /** The user has placed the cursor: what is typed next goes there. */
    fun touch() {
        open = open?.copy(touched = true)
    }

    /** Writes and goes to the next cell, found before the write: that may reorder the rows. Not accepted, the cell stays. */
    fun finish(move: CellMove) {
        if (writing) {
            asked = {}
            return
        }
        val now = open ?: return
        if (table.editOf(now.cell) == null) return drop()
        val target = table.next(now.cell, move)
        val outcome = write(now)
        val instead = asked
        asked = null
        if (outcome == MtCellOutcome.NotWritten) return
        // The listener of the write may have closed the cell.
        if (open?.edit === now.edit) close(outcome)
        // The listener of the closed cell may have opened another one.
        if (instead != null) instead() else if (target != null && open == null) open(target)
    }

    /** Closes the cell for good, with a write if the text is accepted. One that was not is not tried again. */
    fun end() {
        if (writing) {
            asked = {}
            return
        }
        val now = open ?: return
        val outcome = if (now.rejected) MtCellOutcome.NotWritten else write(now)
        asked = null
        if (open?.edit === now.edit) close(outcome)
    }

    fun cancel() = close(MtCellOutcome.Cancelled)

    /** The row is gone, or closed to edits. */
    fun drop() {
        val now = open ?: return
        close(if (isChanged(now)) MtCellOutcome.NotWritten else MtCellOutcome.Unchanged)
    }

    /** One step back. With the text the cell opened with there is none, and the cell closes. */
    private fun undo(now: OpenCell<K>): Boolean {
        if (now.refused == null && now.value.text == now.edit.initial) {
            close(MtCellOutcome.Unchanged)
            return false
        }
        val whole = TextFieldValue(now.edit.initial, TextRange(0, now.edit.initial.length))
        val back = if (now.refused != null) now.value else now.past.lastOrNull() ?: whole
        calm(now)
        open = now.copy(
            value = back,
            touched = back != whole,
            rejected = false,
            refused = null,
            past = if (now.refused != null) now.past else now.past.dropLast(1),
            step = null,
        )
        return true
    }

    private fun isChanged(now: OpenCell<K>): Boolean =
        now.refused != null || now.value.text != now.edit.initial || (now.past.isNotEmpty() && isOutdated(now))

    /** The text the cell opened with is not that of its row any more: typed again, it is a change. */
    private fun isOutdated(now: OpenCell<K>): Boolean =
        now.cell in written || table.editOf(now.cell)?.initial.let { it != null && it != now.edit.initial }

    private fun write(now: OpenCell<K>): MtCellOutcome {
        if (now.refused != null) return MtCellOutcome.NotWritten
        if (!isChanged(now)) return MtCellOutcome.Unchanged
        writing = true
        var returned = false
        val accepted = try {
            now.edit.onCommit(now.value.text).also { returned = true }
        } finally {
            writing = false
            if (!returned) asked = null
        }
        if (accepted) {
            written[now.cell] = now.edit.initial
            return MtCellOutcome.Written
        }
        if (open?.edit === now.edit) open = now.copy(rejected = true)
        return MtCellOutcome.NotWritten
    }

    private fun close(outcome: MtCellOutcome) {
        val now = open ?: return
        open = null
        now.edit.onClose(outcome, now.refused ?: now.value.text)
    }

    /** An untouched text is typed over whole. */
    private fun over(now: OpenCell<K>): TextFieldValue =
        if (now.touched) now.value else now.value.copy(selection = TextRange(0, now.value.text.length))

    private fun insert(text: String) {
        val now = open ?: return
        val inserted = text.trim { it in LINE_BREAKS }
        when {
            inserted.isEmpty() -> Unit
            now.edit.end && inserted.hasBreaks() -> {
                open = now.copy(rejected = true, refused = inserted)
                now.edit.onRefused(inserted)
            }
            else -> {
                put(over(now).typed(inserted.inOneLine()), CellStep.Typing)
                // Ctrl+Z goes back by words.
                if (inserted == " ") open = open?.copy(step = null)
            }
        }
    }

    private fun moveCursor(value: TextFieldValue) {
        open = open?.copy(value = value, touched = true, step = null)
    }

    private fun put(value: TextFieldValue, step: CellStep) {
        val now = open ?: return
        calm(now)
        open = now.copy(
            value = value,
            touched = true,
            rejected = false,
            refused = null,
            past = if (step == now.step) now.past else now.past + now.value,
            step = step,
        )
    }

    private fun calm(now: OpenCell<K>) {
        if (now.refused != null) now.edit.onRefused(null)
    }
}
