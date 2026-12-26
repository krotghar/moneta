package app.moneta.feature.operations.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.table.MtTableGesture
import app.moneta.core.designsystem.table.MtTableHit
import app.moneta.core.designsystem.table.MtTableState
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.feature.operations.deletion.OperationDeletion
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.afterDelete
import app.moneta.feature.operations.table.logic.EditAccess
import app.moneta.feature.operations.table.logic.EditField
import app.moneta.feature.operations.table.logic.PostWay
import app.moneta.feature.operations.table.logic.TableRow
import kotlinx.datetime.LocalDate
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/** What is open over the table, at [anchor] in window pixels. */
internal sealed interface TableMenu {
    val anchor: Rect

    class Row(val key: String, override val anchor: Rect) : TableMenu
    class Category(val key: String, override val anchor: Rect) : TableMenu
    class Account(val key: String, override val anchor: Rect) : TableMenu
    class Tags(val key: String, override val anchor: Rect) : TableMenu
    class PostDate(val occurrence: PlannedOccurrence, val way: PostWay.AskDate, override val anchor: Rect) : TableMenu
}

/** The actions of the operations table, shared by its cells, menus, keys and card. */
@Stable
internal class TableHost(
    val model: OperationsTableViewModel,
    val edits: OperationEdits,
    private val deletion: OperationDeletion,
    val card: MtCardState<String>,
    val table: MtTableState<String>,
    private val guard: MtLeaveGuard?,
) {
    var menu by mutableStateOf<TableMenu?>(null)

    /** The card lies over the table: only a click opens it. */
    var cardOverlays: Boolean = false

    /** The comment has a column of its own; without it the comment is typed in the card. */
    var commentColumn: Boolean = false

    /** The operation whose comment the card should open for typing. */
    var commentAsked by mutableStateOf<String?>(null)

    val searchFocus = FocusRequester()

    /** Occurrences being posted: their card waits for the operation instead of closing. */
    val posting = mutableStateSetOf<String>()

    private var escapeReleaseDue = false

    val base: TableBase? get() = model.base.value

    fun row(key: String?): TableRow? = base?.row(key)

    fun access(row: TableRow, field: EditField): EditAccess = base?.access(row, field) ?: EditAccess.None(null)

    fun onCurrent(key: String) {
        if (!cardOverlays) card.show(key)
    }

    fun onHit(hit: MtTableHit<String>) {
        val row = row(hit.key) ?: return
        when (hit.gesture) {
            MtTableGesture.Menu -> menu = TableMenu.Row(hit.key, Rect(hit.at, hit.at))
            MtTableGesture.Click -> {
                card.show(hit.key)
                val marks = hit.shift || hit.command
                if (hit.column == TableColumn.CATEGORY && !marks && !asking) openCategory(row, hit.cell)
            }
            MtTableGesture.DoubleClick -> fieldOf(hit.column)?.let { if (!asking) change(row, it) }
        }
    }

    /** The search gives the keyboard to the table; without rows there is none, and the field keeps it. */
    fun leaveSearch(byEscape: Boolean) {
        escapeReleaseDue = byEscape
        table.focus()
    }

    /** The release of the Esc that left the search comes to the table and must not go «back». */
    fun onTableKey(event: KeyEvent): Boolean {
        if (event.key != Key.Escape) return false
        val taken = event.type == KeyEventType.KeyUp && escapeReleaseDue
        escapeReleaseDue = false
        return taken
    }

    fun openCategory(row: TableRow, anchor: Rect) {
        if (access(row, EditField.Category) == EditAccess.Allowed) menu = TableMenu.Category(row.key, anchor)
    }

    /** Opens the field of the cell, or the form where only it changes the field. */
    fun change(row: TableRow, field: EditField) {
        val id = row.operation?.id ?: return
        when (access(row, field)) {
            EditAccess.Allowed -> when (field) {
                EditField.Payee, EditField.Amount -> editCell(row.key, field)
                EditField.Comment -> if (commentColumn) editCell(row.key, field) else askComment(row.key)
                EditField.Category, EditField.Date, EditField.Account, EditField.Tags -> Unit
            }
            is EditAccess.InForm -> openForm(id)
            is EditAccess.None -> Unit
        }
    }

    private fun editCell(key: String, field: EditField) {
        if (!isListed(key)) return
        if (cardOverlays && card.shown != null) {
            // The card lies over the amounts. The focus leaves it first, or it would be taken back from the field.
            table.focus()
            card.close()
        }
        table.edit(key, columnOf(field))
    }

    private fun askComment(key: String) {
        card.show(key)
        if (card.shown == key) commentAsked = key
    }

    private fun isListed(key: String): Boolean = (model.state.value as? TableUiState.Content)?.rows?.any { it.key == key } == true

    fun openForm(id: OperationId) = card.show(FeedDetail.Edit(id).encode())

    /** What the keys act on: what the card shows, without a card — the current row while it is in the list. */
    private fun target(): TableRow? = when (val shown = FeedDetail.decode(card.shown)) {
        null -> table.current?.takeIf(::isListed)?.let(::row)
        is FeedDetail.Operation, is FeedDetail.Planned -> row(shown.encode())
        is FeedDetail.Edit, FeedDetail.New, is FeedDetail.Post -> null
    }

    fun onShortcut(shortcut: MtShortcut): Boolean {
        // Backspace meant for a digit of the form must not delete the operation; `target` has none for a form either.
        if (guard?.formOpen == true) return false
        if (menu != null || table.editing != null || shortcut.shift) return false
        if (shortcut.command) return (shortcut.key == Key.F).also { if (it) searchFocus.requestFocus() }
        when (shortcut.key) {
            Key.Slash -> searchFocus.requestFocus()
            Key.LeftBracket -> model.step(-1)
            Key.RightBracket -> model.step(1)
            Key.Enter -> target()?.let { change(it, EditField.Amount) } ?: return false
            Key.C -> target()?.let { openCategory(it, categoryAnchor(it.key)) } ?: return false
            Key.Delete, Key.Backspace -> target()?.operation?.let { delete(it.id) } ?: return false
            else -> return false
        }
        return true
    }

    /** The cell of the row while it is on screen, otherwise the field of the card. */
    private fun categoryAnchor(key: String): Rect {
        val cell = table.boundsOf(key, TableColumn.CATEGORY)?.takeIf { it.top >= tableArea.top && it.bottom <= tableArea.bottom }
        return cell?.takeUnless { cardOverlays && card.shown != null } ?: cardCategory ?: tableArea.topLeft.let { Rect(it, it) }
    }

    /** The table and the category field of the card, in window pixels. */
    var tableArea: Rect = Rect.Zero
    var cardCategory: Rect? = null

    fun delete(id: OperationId) {
        if (FeedDetail.decode(card.shown).let { it != null && it.afterDelete(id) == null }) card.replace(null)
        deletion.delete(id)
    }

    fun post(occurrence: PlannedOccurrence, anchor: Rect) {
        when (val way = base?.postWay(occurrence) ?: return) {
            PostWay.Now -> post(occurrence, date = null)
            is PostWay.AskDate -> menu = TableMenu.PostDate(occurrence, way, anchor)
            PostWay.Form -> openPostForm(occurrence)
        }
    }

    /** [date] — the one chosen for an occurrence of a past month; `null` — the one the form would take. */
    fun post(occurrence: PlannedOccurrence, date: LocalDate?) {
        val shown = FeedDetail.Planned(occurrence.key).encode()
        if (!posting.add(shown)) return
        edits.post(
            key = occurrence.key,
            date = date,
            onForm = { openPostForm(occurrence) },
            onPosted = { id -> if (card.shown == shown) card.replace(FeedDetail.Operation(id).encode()) },
        ).invokeOnCompletion { posting -= shown }
    }

    fun openPostForm(occurrence: PlannedOccurrence, editPlanned: Boolean = false) =
        card.show(FeedDetail.Post(occurrence.key, editPlanned).encode())

    fun skip(occurrence: PlannedOccurrence) {
        edits.skip(occurrence.key)
    }

    /** A move to another card waits for the answer about unsaved text: nothing else may open meanwhile. */
    private val asking: Boolean get() = guard?.asking == true
}

private fun fieldOf(column: String): EditField? = when (column) {
    TableColumn.DATE -> EditField.Date
    TableColumn.PAYEE -> EditField.Payee
    TableColumn.ACCOUNT -> EditField.Account
    TableColumn.COMMENT -> EditField.Comment
    TableColumn.AMOUNT -> EditField.Amount
    else -> null
}

private fun columnOf(field: EditField): String = when (field) {
    EditField.Date -> TableColumn.DATE
    EditField.Payee -> TableColumn.PAYEE
    EditField.Category -> TableColumn.CATEGORY
    EditField.Account -> TableColumn.ACCOUNT
    EditField.Comment, EditField.Tags -> TableColumn.COMMENT
    EditField.Amount -> TableColumn.AMOUNT
}

internal fun TableBase.access(row: TableRow, field: EditField): EditAccess =
    row.access(field, refs.names.accounts, refs.today, linkedToGoal = row.operation?.id in goalOperations)

@Composable
internal fun rememberTableHost(card: MtCardState<String>): TableHost {
    val model = koinViewModel<OperationsTableViewModel>()
    val edits = koinInject<OperationEdits>()
    val deletion = koinInject<OperationDeletion>()
    val table = rememberMtTableState<String>()
    val guard = LocalLeaveGuard.current
    val overlays = LocalWindowLayout.current.size?.cardOverlays == true
    val host = remember(model, edits, deletion, card, table, guard) { TableHost(model, edits, deletion, card, table, guard) }
    SideEffect { host.cardOverlays = overlays }
    return host
}
