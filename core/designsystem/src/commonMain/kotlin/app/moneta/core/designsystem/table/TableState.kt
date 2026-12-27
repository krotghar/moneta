package app.moneta.core.designsystem.table

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.input.TextFieldValue
import app.moneta.core.designsystem.component.EarlyKey
import app.moneta.core.designsystem.component.FieldKeys
import app.moneta.core.designsystem.component.KeyOwners
import app.moneta.core.designsystem.component.PageKey
import app.moneta.core.designsystem.component.keyPage
import app.moneta.core.designsystem.component.capturesPageKeys
import kotlin.math.floor

/** What the table is showing now: set after every composition and layout. */
internal class TableView<K : Any> {
    /** The body is on screen: before and after that there is nothing to give the focus to, and no field to take keys for. */
    var attached = false
    var rows: TableRows<K> = TableRows(0, { error("No rows") })
    var columns: List<String> = emptyList()
    var editable: List<Int> = emptyList()
    var editableCell: (row: Int, column: Int) -> Boolean = { _, _ -> false }
    var editOf: (row: Int, column: Int) -> MtCellEdit? = { _, _ -> null }

    /** Gives [MtShortcuts] a Ctrl/Cmd+Z the cell has no use for. */
    var passUndo: () -> Unit = {}

    /** The keys go to the shell again, though the session of the field is still open. */
    var fieldClosed: () -> Unit = {}

    /** A combination pressed in the open cell that is not the field's. */
    var onCommand: (PageKey) -> Boolean = { false }

    /** A key of the page while no cell is open. */
    var onFreeKey: (PageKey) -> Boolean = { false }
    var focusTaken: () -> Boolean = { false }

    /** A digit typed on by heart after the cell has closed is a part of an amount and must not open another section. */
    private var digitsUntil = 0.0

    fun cellClosed() {
        digitsUntil = (keyPage ?: return).now + DIGITS_AFTER_CELL
    }

    fun takesDigit(): Boolean {
        val taken = (keyPage ?: return false).now < digitsUntil
        if (taken) cellClosed()
        return taken
    }

    /** The focus is somewhere in the table. */
    var hasFocus = false
    var slots: List<ColumnSlot> = emptyList()
    var rowPx = 1f
    var gap = 0f
    var origin = Offset.Zero
    var onCurrent: (K) -> Unit = {}

    /** The table took the press of Esc: the release is its too, or it would go «back». */
    var escapeTaken = false

    /** When the table was clicked last: a click in the field that opens right after it belongs to the same series. */
    var clickedAt: Long? = null

    /** An extra click of a double or a triple one: it would put the cursor inside the number, and what is typed too. */
    fun isExtraClick(time: Long): Boolean {
        val extra = clickedAt?.let { time - it <= CLICK_SERIES } == true
        clickedAt = time.takeIf { extra }
        return extra
    }

    private companion object {
        const val CLICK_SERIES = 400L
        const val DIGITS_AFTER_CELL = 1000.0
    }
}

/** The cursor, the marks and the open field of an [MtTable]. All by row key. */
@Stable
class MtTableState<K : Any> internal constructor(val list: LazyListState, marks: Set<K> = emptySet()) {
    private var held by mutableStateOf(TableSelection(base = marks, marked = marks))
    internal var selection: TableSelection<K>
        get() = held
        private set(value) {
            held = value
            current = value.current
            marked = value.marked
        }
    internal val input = CellInput(
        object : CellTable<K> {
            override fun editOf(cell: MtCell<K>): MtCellEdit? {
                val row = view.rows.indexOf(cell.key) ?: return null
                val column = view.columns.indexOf(cell.column)
                return if (view.editableCell(row, column)) view.editOf(row, column) else null
            }

            override fun next(from: MtCell<K>, move: CellMove): MtCell<K>? = nextCell(from, move)
        },
    )

    /** The field over the open cell: one for the whole edit, however many cells it goes through. */
    internal val field = CellFocus()
    internal val view = TableView<K>()
    internal val focusRequester = FocusRequester()

    /** Neither is a `derivedStateOf`: in a browser it now and then keeps the value from before the last change. */
    var current: K? by mutableStateOf(null)
        private set

    var marked: Set<K> by mutableStateOf(marks)
        private set

    val editing: MtCell<K>? get() = input.open?.cell

    /**
     * Opens the cell with its text selected, or with [typed] in its place, as typing over a selected cell does. One that is
     * open already is written first.
     */
    fun edit(key: K, column: String, typed: String = "") {
        if (view.columns.isEmpty()) {
            asked = { edit(key, column, typed) }
            return
        }
        change { input.open(MtCell(key, column), typed) }
    }

    /** Asked for before the table has any rows. */
    private var asked: (() -> Unit)? = null

    /** Closes the cell, dropping what was typed in it. */
    fun closeEditor() = change { input.cancel() }

    /** Writes the cell and closes it, now: for whoever is about to change what the table shows. */
    fun finishEditor() {
        keys.flush()
        change { input.end() }
    }

    /** The keys of the page while the user works in the table: with a cell open and with the cursor alone. */
    private val keys = FieldKeys(
        shown = { input.open?.value ?: TextFieldValue() },
        press = ::press,
        isOpen = { input.open != null && !(field.left && view.focusTaken()) },
        command = { view.onCommand(it) },
        free = { key ->
            yieldFocus()
            // By «/» or by a click a field elsewhere has got the focus: the key is its.
            KeyOwners.base != null && view.onFreeKey(key)
        },
    )

    /** The user works in the table from now on, whatever has the focus. */
    private fun own() {
        if (view.attached) KeyOwners.setBase(keys)
    }

    /** Something else has taken the focus. While nobody has it the keys stay the table's. */
    internal fun yieldFocus() {
        if (!view.hasFocus && view.focusTaken()) KeyOwners.release(keys)
    }

    internal fun focusMoved(now: Boolean) {
        view.hasFocus = now
        // Whoever has it is known when the change is over.
        if (now) own() else keyPage?.onFrame { yieldFocus() }
    }

    /** In a browser a click elsewhere does not take the focus. */
    internal fun pressedElsewhere() {
        if (!capturesPageKeys || KeyOwners.base !== keys) return
        finishEditor()
        KeyOwners.release(keys)
    }

    /** A key for the open cell. */
    internal fun press(key: EarlyKey) {
        var passed = false
        change { passed = !input.press(key) }
        if (passed) view.passUndo()
    }

    /** The field has made a change itself. In a browser only after a key it was left: all the others come from the page. */
    internal fun hear(next: TextFieldValue) {
        val before = field.given
        field.hear(next)
        if (capturesPageKeys && next.text != before.text && !keys.isWaiting) return
        change { input.hear(before, next, late = field.shownEdit !== input.open?.edit) }
    }

    /** Everything that opens, closes or moves the cell goes through here: the row, the focus and the keys follow it. */
    private fun change(action: () -> Unit) {
        val before = input.open
        try {
            action()
        } finally {
            follow(before, input.open)
        }
    }

    private fun follow(before: OpenCell<K>?, now: OpenCell<K>?) {
        if (now != null && now.edit !== before?.edit) {
            select(selection.focus(view.rows, now.cell.key))
            reveal(now.cell.key)
            field.left = false
            if (!field.focused) field.awaited = true
            own()
        }
        if (now == null && before != null) {
            field.awaited = false
            if (field.focused) {
                // Now, not when the field is gone: what is pressed next is for the table.
                field.focused = false
                focus()
            }
            view.fieldClosed()
            view.cellClosed()
        }
    }

    internal fun attach() {
        view.attached = true
        if (input.open != null) own()
    }

    /** The table has given [view] its rows and columns. */
    internal fun viewed() {
        val edit = asked ?: return
        asked = null
        edit()
    }

    /** The table goes away, and the cell with it: written, unless its row is gone or closed to edits. */
    internal fun detach() {
        view.attached = false
        keys.flush()
        leave()
        KeyOwners.release(keys)
    }

    private fun leave() = change {
        val cell = input.open?.cell
        if (cell != null && !canEdit(cell) && !lostColumn(cell)) input.drop() else input.end()
    }

    internal fun focused(now: Boolean) {
        if (now && input.open == null) {
            // Asked for before the cell has closed.
            focus()
            return
        }
        val before = field.focused
        field.focused = now
        if (now) {
            field.awaited = false
            field.left = false
            own()
        }
        // Somebody else took the focus: it is not given back to the table.
        if (before && !now) {
            keys.flush()
            change { input.finish(CellMove.None) }
            field.left = input.open != null
        }
    }

    /** Makes the row current and scrolls to it, if it is in the list. The caller knows the row: `onCurrent` is not called. */
    fun select(key: K) {
        if (view.rows.indexOf(key) == null) return
        selection = selection.focus(view.rows, key)
        reveal(key)
    }

    /** The column is hidden, as on a narrower window, while the row is still there. */
    private fun lostColumn(cell: MtCell<K>): Boolean = view.rows.indexOf(cell.key) != null && cell.column !in view.columns

    private fun canEdit(cell: MtCell<K>): Boolean {
        val row = view.rows.indexOf(cell.key) ?: return false
        return view.editableCell(row, view.columns.indexOf(cell.column))
    }

    /** Scrolls the list as little as needed to have the row fully in view. */
    fun reveal(key: K) {
        val index = view.rows.indexOf(key) ?: return
        val viewport = list.layoutInfo.viewportSize.height
        if (viewport <= 0) return
        val top = index * view.rowPx - scrollPx()
        when {
            top < 0 -> list.requestScrollToItem(index)
            top + view.rowPx > viewport -> list.requestScrollToItem(index, (view.rowPx - viewport).toInt())
        }
    }

    fun focus() {
        own()
        if (view.attached) focusRequester.requestFocus()
    }

    /** The cell in window pixels; `null` — no such row or column. */
    fun boundsOf(key: K, column: String): Rect? {
        val row = view.rows.indexOf(key) ?: return null
        val slot = view.slots.getOrNull(view.columns.indexOf(column)) ?: return null
        return cellRect(row, slot).translate(view.origin)
    }

    fun clearMarks() {
        selection = selection.clearMarks()
    }

    /** A change made by the user: the new current row is reported. */
    internal fun select(next: TableSelection<K>) {
        val before = selection.current
        selection = next
        val after = next.current
        if (after != null && after != before) view.onCurrent(after)
    }

    /** Until the first rows come the list is loading: an empty one says nothing about the marks. */
    private var hadRows = false

    /**
     * The rows or the columns changed: marks of the gone rows are dropped, and so is a field whose row is gone or closed
     * to edits; a field that lost its column writes.
     */
    internal fun rowsChanged() {
        if (view.rows.size > 0) hadRows = true
        if (hadRows) selection = selection.retain(view.rows)
        val cell = editing ?: return
        if (lostColumn(cell) || !canEdit(cell)) {
            keys.flush()
            leave()
        }
    }

    internal fun scrollPx(): Float = list.firstVisibleItemIndex * view.rowPx + list.firstVisibleItemScrollOffset

    internal fun rowAt(y: Float): Int? =
        floor((y + scrollPx()) / view.rowPx).toInt().takeIf { it in 0 until view.rows.size }

    /** In pixels of the table body. */
    internal fun cellRect(row: Int, slot: ColumnSlot): Rect =
        Rect(Offset(slot.x, row * view.rowPx - scrollPx()), Size(slot.width, view.rowPx))

    private fun nextCell(cell: MtCell<K>, move: CellMove): MtCell<K>? {
        val rows = view.rows
        val from = CellPosition(rows.indexOf(cell.key) ?: return null, view.columns.indexOf(cell.column))
        val target = when (move) {
            CellMove.None -> null
            CellMove.Down -> nextEditable(from, 1, rows.size, listOf(from.column), view.editableCell)
            CellMove.Up -> nextEditable(from, -1, rows.size, listOf(from.column), view.editableCell)
            CellMove.Next -> nextEditable(from, 1, rows.size, view.editable, view.editableCell)
            CellMove.Previous -> nextEditable(from, -1, rows.size, view.editable, view.editableCell)
        } ?: return null
        return MtCell(rows.keyAt(target.row) ?: return null, view.columns.getOrNull(target.column) ?: return null)
    }
}

/** [marks] — marked from the start, even before their rows come; read once. */
@Composable
fun <K : Any> rememberMtTableState(marks: Set<K> = emptySet()): MtTableState<K> {
    val list = rememberLazyListState()
    return remember(list) { MtTableState(list, marks) }
}
