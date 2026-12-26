package app.moneta.core.designsystem.table

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.floor

/** One opening of a field: a new one for every [MtTableState.edit]. */
internal class CellEdit<K : Any>(val cell: MtCell<K>, val typed: String) {
    /** Typed between opening the field and its focus: the focus comes a frame or two later, the keys go to the table. */
    val early = StringBuilder()
    var earlyEnter = false

    /** The field has had the focus: from now on the keys are its own. */
    var reached = false

    /** The focus is the field's, so whoever closes it gives the focus back to the table. */
    var holdsFocus = false

    /** Writes the text of the field, if changed. */
    var write: () -> Unit = {}
}

internal enum class CellMove { None, Down, Up, Next, Previous }

/** What the table is showing now: set after every composition and layout. */
internal class TableView<K : Any> {
    /** The body is on screen: before and after that there is nothing to give the focus to. */
    var attached = false
    var rows: TableRows<K> = TableRows(0, { error("No rows") })
    var columns: List<String> = emptyList()
    var editable: List<Int> = emptyList()
    var editableCell: (row: Int, column: Int) -> Boolean = { _, _ -> false }
    var slots: List<ColumnSlot> = emptyList()
    var rowPx = 1f
    var gap = 0f
    var origin = Offset.Zero
    var onCurrent: (K) -> Unit = {}

    /** The table took the press of Esc: the release is its too, or it would go «back». */
    var escapeTaken = false
}

/** The cursor, the marks and the open field of an [MtTable]. All by row key. */
@Stable
class MtTableState<K : Any> internal constructor(val list: LazyListState) {
    internal var selection by mutableStateOf(TableSelection<K>())
        private set
    internal var session by mutableStateOf<CellEdit<K>?>(null)
        private set
    internal val view = TableView<K>()
    internal val focusRequester = FocusRequester()

    val current: K? by derivedStateOf { selection.current }

    val marked: Set<K> by derivedStateOf { selection.marked }

    val editing: MtCell<K>? get() = session?.cell

    /** Opens the field of the cell; [typed] replaces its text, as typing over a selected cell does. */
    fun edit(key: K, column: String, typed: String = "") {
        val index = view.columns.indexOf(column)
        if (view.columns.isNotEmpty() && index !in view.editable) return
        if (view.rows.indexOf(key)?.let { view.editableCell(it, index) } == false) return
        session = CellEdit(MtCell(key, column), typed)
        select(selection.focus(view.rows, key))
        reveal(key)
    }

    /** Closes the field, dropping what was typed in it. */
    fun closeEditor() {
        session = null
    }

    /** Makes the row current and scrolls to it, if it is in the list. The caller knows the row: `onCurrent` is not called. */
    fun select(key: K) {
        if (view.rows.indexOf(key) == null) return
        selection = selection.focus(view.rows, key)
        reveal(key)
    }

    /**
     * The field goes away without the user closing it, with the table or with its column: what is typed in a focused one
     * is written, once, unless its row is gone or closed to edits.
     */
    internal fun leave() {
        val edit = session ?: return
        session = null
        if (!edit.holdsFocus) return
        edit.holdsFocus = false
        if (canEdit(edit.cell) || lostColumn(edit.cell)) edit.write()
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

    /**
     * The rows or the columns changed: marks of the gone rows are dropped, and so is a field whose row is gone or closed
     * to edits; a field that lost its column writes.
     */
    internal fun rowsChanged() {
        selection = selection.retain(view.rows)
        val cell = editing ?: return
        if (lostColumn(cell)) leave() else if (!canEdit(cell)) closeEditor()
    }

    internal fun scrollPx(): Float = list.firstVisibleItemIndex * view.rowPx + list.firstVisibleItemScrollOffset

    internal fun rowAt(y: Float): Int? =
        floor((y + scrollPx()) / view.rowPx).toInt().takeIf { it in 0 until view.rows.size }

    /** In pixels of the table body. */
    internal fun cellRect(row: Int, slot: ColumnSlot): Rect =
        Rect(Offset(slot.x, row * view.rowPx - scrollPx()), Size(slot.width, view.rowPx))

    /**
     * Ends the field with [commit] (`false` — the text is not accepted, the field stays) and opens the one [move] leads
     * to, found before the commit: it may reorder the rows.
     */
    internal fun finish(edit: CellEdit<K>, move: CellMove, commit: () -> Boolean) {
        if (session !== edit) return
        val rows = view.rows
        val row = rows.indexOf(edit.cell.key) ?: return
        val column = view.columns.indexOf(edit.cell.column)
        if (!view.editableCell(row, column)) {
            closeEditor()
            return
        }
        val from = CellPosition(row, column)
        val target = when (move) {
            CellMove.None -> null
            CellMove.Down -> nextEditable(from, 1, rows.size, listOf(column), view.editableCell)
            CellMove.Up -> nextEditable(from, -1, rows.size, listOf(column), view.editableCell)
            CellMove.Next -> nextEditable(from, 1, rows.size, view.editable, view.editableCell)
            CellMove.Previous -> nextEditable(from, -1, rows.size, view.editable, view.editableCell)
        }
        val targetKey = target?.let { rows.keyAt(it.row) }
        val targetColumn = target?.let { view.columns.getOrNull(it.column) }
        if (!commit() || session !== edit) return
        closeEditor()
        if (targetKey != null && targetColumn != null) edit(targetKey, targetColumn)
    }
}

@Composable
fun <K : Any> rememberMtTableState(): MtTableState<K> {
    val list = rememberLazyListState()
    return remember(list) { MtTableState(list) }
}
