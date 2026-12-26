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
            MtTableGesture.DoubleClick -> Unit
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

    fun openForm(id: OperationId) = card.show(FeedDetail.Operation(id).encode())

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
