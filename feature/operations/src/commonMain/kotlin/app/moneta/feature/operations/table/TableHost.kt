package app.moneta.feature.operations.table

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalViewConfiguration
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.mtLayerOpening
import app.moneta.core.designsystem.table.MtTableGesture
import app.moneta.core.designsystem.table.MtTableHit
import app.moneta.core.designsystem.table.MtTableState
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.afterDelete
import app.moneta.feature.operations.feed.isForm
import app.moneta.feature.operations.table.logic.EditAccess
import app.moneta.feature.operations.table.logic.EditField
import app.moneta.feature.operations.table.logic.PostWay
import app.moneta.feature.operations.table.logic.TableFilter
import app.moneta.feature.operations.table.logic.TableRow
import app.moneta.feature.operations.table.logic.TableView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** What is open over the table, at [anchor] in window pixels. */
internal sealed interface TableMenu {
    val anchor: Rect

    class Row(val key: String, override val anchor: Rect) : TableMenu
    class Category(val key: String, override val anchor: Rect) : TableMenu
    class Account(val key: String, override val anchor: Rect) : TableMenu
    class Tags(val key: String, override val anchor: Rect) : TableMenu
    class PostDate(val occurrence: PlannedOccurrence, val way: PostWay.AskDate, override val anchor: Rect) : TableMenu

    /** A field of the marked rows; [keys] — the ones marked when it was opened. */
    class Bulk(val field: BulkField, val keys: Set<String>, val incomeOnly: Boolean, override val anchor: Rect) : TableMenu
}

/** The actions of the operations table, shared by its cells, menus, keys and card. */
@Stable
internal class TableHost(
    val model: OperationsTableViewModel,
    val edits: OperationEdits,
    val card: MtCardState<String>,
    val table: MtTableState<String>,
    private val guard: MtLeaveGuard?,
    private val scope: CoroutineScope,
) {
    var menu by mutableStateOf<TableMenu?>(null)

    /** What an action on the marked rows waits to be told. */
    var bulkAsk by mutableStateOf<BulkAsk?>(null)

    /** The buttons of the bar, in window pixels: their menus open from them. */
    val barAnchors = mutableMapOf<BulkField, Rect>()

    /** The card lies over the table: only a click opens it. */
    var cardOverlays: Boolean = false

    /** The comment has a column of its own; without it the comment is typed in the card. */
    var commentColumn: Boolean = false

    /** The operation whose comment the card should open for typing. */
    var commentAsked by mutableStateOf<String?>(null)

    val searchFocus = FocusRequester()

    /** Counts how many times «Новая операция» was asked for over its open form: the cursor comes back to it. */
    var formAsked by mutableIntStateOf(0)

    /**
     * Occurrences being posted or skipped: a second click does nothing, and the card waits for the outcome. So are the
     * rows an action on the marked ones is posting or deleting, until they leave the list.
     */
    val busy = mutableStateSetOf<String>()

    /** The operation just posted, whose card has taken the place of the occurrence's one. */
    var postedCard by mutableStateOf<String?>(null)
        private set

    /** The time in which a second click makes a double one. */
    var doubleClickMillis: Long = 300

    /** The clicked row, whose card has not taken the place of the card [over] yet. */
    private class Opening(val key: String, val over: String?, val job: Job)

    /** On [cardOverlays] the card waits for [doubleClickMillis]: opened at once, it would lie under the second click. */
    private var opening: Opening? = null

    /** The keys act on the clicked row already, unless the card has been changed since. */
    private val awaited: String? get() = opening?.takeIf { it.over == card.shown && it.job.isActive }?.key

    private fun openCard(key: String) {
        val over = card.shown
        opening = Opening(key, over, scope.launch {
            delay(doubleClickMillis)
            if (card.shown == over) card.show(key)
        })
    }

    fun cancelOpening() {
        opening?.job?.cancel()
        opening = null
    }

    /** The card went away with its record: the keys have nothing to act on until the user chooses a row. */
    private var nothingChosen = false

    /**
     * The card the user has opened since the list was last changed or the rows marked: only for it may the keys act on a
     * row the list does not have.
     */
    private var reachable: Pair<String, TableFilter>? = null

    /** A card there already, as a restored one, has not been opened here. */
    private var shownBefore: String? = card.shown

    fun onCardShown(shown: String?) {
        if (shown == shownBefore) return
        shownBefore = shown
        reachable = shown?.let { key -> filter?.let { key to it } }
    }

    fun forgetReachable() {
        reachable = null
    }

    private val filter: TableFilter? get() = (model.state.value as? TableUiState.Content)?.filter

    /** A filter or the search hands the keyboard to the table: its keys act on the rows at once. */
    var focusAsked by mutableStateOf(false)

    private var deletePressedAt: TimeMark? = null

    /** What the platform said of the press under way. */
    private var pressRepeats: Boolean? = null

    private var escapeReleaseDue = false

    val base: TableBase? get() = model.base.value

    /** The form writes its operation whole: an action on the marked rows would be silently taken back by its save. */
    val formOpen: Boolean get() = guard?.formOpen == true || FeedDetail.decode(card.shown).isForm

    /** The rows that have left the lists are done with. */
    fun settle(base: TableBase) {
        if (busy.isEmpty()) return
        val listed = (base.operations.rows.asSequence() + base.planned.asSequence()).mapTo(HashSet()) { it.key }
        busy.retainAll(listed)
    }

    fun row(key: String?): TableRow? = base?.row(key)

    /**
     * The marked rows that are shown, in their order: whatever acts on the marks takes these and nothing else. Read at
     * the moment of the action.
     */
    fun selected(): List<TableRow> {
        val marked = table.marked
        if (marked.isEmpty()) return emptyList()
        return (model.state.value as? TableUiState.Content)?.rows?.filter { it.key in marked }.orEmpty()
    }

    fun access(row: TableRow, field: EditField): EditAccess = base?.access(row, field) ?: EditAccess.None(null)

    /** The card and the marked row are always about one operation. Over the table a closed card stays closed. */
    fun onCurrent(key: String) {
        nothingChosen = false
        cancelOpening()
        if (!cardOverlays || card.shown != null) card.show(key)
    }

    /**
     * The row of the shown card becomes the current one, wherever the card was opened from; also when an edited
     * form keeps the card after another row was marked.
     */
    suspend fun follow(shown: String?) {
        nothingChosen = nothingChosen && shown == null
        val key = when (val detail = FeedDetail.decode(shown)) {
            is FeedDetail.Operation, is FeedDetail.Planned -> shown
            is FeedDetail.Edit -> FeedDetail.Operation(detail.id).encode()
            else -> null
        } ?: return
        if (table.current == key) return
        model.state.first { isListed(key) }
        // The table gets the rows with the next composition.
        repeat(FOLLOW_FRAMES) {
            withFrameNanos {}
            if (table.current == key || table.editing != null) return
            table.select(key)
        }
    }

    /**
     * Scrolls to what the user has just added, unless the filter hides it. Only scrolls: the current row and the keys
     * stay where they are, and the next line is typed on.
     */
    suspend fun showAdded(added: Added) {
        val asked = filter ?: return
        // «Разнести» lists it once the budget has named it. Later than that, or under another filter, the table is left alone.
        val key = withTimeoutOrNull(ADDED_WAIT) {
            model.state.mapNotNull { it as? TableUiState.Content }
                .takeWhile { it.filter == asked }
                .mapNotNull { content -> content.base.keyOf(added)?.takeIf { key -> content.rows.any { it.key == key } } }
                .firstOrNull()
        } ?: return
        // The table gets the rows with the next composition.
        repeat(FOLLOW_FRAMES) {
            withFrameNanos {}
            if (table.editing != null) return
            if (table.boundsOf(key, TableColumn.AMOUNT) != null) return table.reveal(key)
        }
    }

    private fun TableBase.keyOf(added: Added): String? = when (added) {
        is Added.Operation -> row(added.id)?.key
        is Added.Plan -> planned.firstOrNull { it.occurrence?.key?.recurringOperationId == added.id }?.key
    }

    fun onHit(hit: MtTableHit<String>) {
        val row = row(hit.key) ?: return
        nothingChosen = false
        cancelOpening()
        when (hit.gesture) {
            MtTableGesture.Menu -> menu = TableMenu.Row(hit.key, Rect(hit.at, hit.at))
            MtTableGesture.Click -> {
                val marks = hit.shift || hit.command
                // Over the table the card would cover the rows still being marked.
                if (!cardOverlays) card.show(hit.key) else if (!marks) openCard(hit.key)
                if (hit.column == TableColumn.CATEGORY && !marks && !asking) openCategory(row, hit.cell)
            }
            MtTableGesture.DoubleClick -> {
                val field = fieldOf(hit.column)
                val opened = field != null && !asking && change(row, field)
                if (!opened) card.show(hit.key)
            }
        }
    }

    /** Where the table stood under [filter]. */
    private class Place(val filter: TableFilter, val index: Int, val offset: Int)

    private var beforeSearch: Place? = null

    fun search(text: String) {
        focusAsked = false
        val shown = (model.state.value as? TableUiState.Content)?.filter
        if (model.query.isBlank() && text.isNotBlank() && shown?.query?.isBlank() == true) {
            beforeSearch = Place(shown.copy(query = ""), table.list.firstVisibleItemIndex, table.list.firstVisibleItemScrollOffset)
        }
        model.type(text)
    }

    /** Other rows are shown from their start; the ones left for a search — from where they were left. */
    fun onFilterChanged(filter: TableFilter) {
        forgetReachable()
        cancelOpening()
        val left = beforeSearch?.takeIf { it.filter == filter.copy(query = "") && filter.query.isBlank() }
        if (filter.query.isBlank()) beforeSearch = null
        table.list.requestScrollToItem(left?.index ?: 0, left?.offset ?: 0)
    }

    /** The search gives the keyboard to the table; without rows there is none, and the field keeps it. */
    fun leaveSearch(byEscape: Boolean) {
        escapeReleaseDue = byEscape
        table.focus()
    }

    /** The release of the Esc that left the search comes to the table and must not go «back». */
    fun onTableKey(event: KeyEvent): Boolean {
        if (event.key != Key.Escape) return false
        cancelOpening()
        val taken = event.type == KeyEventType.KeyUp && escapeReleaseDue
        escapeReleaseDue = false
        return taken
    }

    fun openCategory(row: TableRow, anchor: Rect) {
        if (access(row, EditField.Category) != EditAccess.Allowed) return
        // What is typed from here on is the search of the menu.
        mtLayerOpening()
        menu = TableMenu.Category(row.key, anchor)
    }

    /**
     * For what changes the rows shown: a cell in edit is written first, while its row is still there. A click elsewhere
     * does not take the focus on the web.
     */
    fun leaveField() {
        table.finishEditor()
    }

    fun step(delta: Int) {
        leaveField()
        model.step(delta)
    }

    fun setView(view: TableView) {
        leaveField()
        model.setView(view)
        focusAsked = true
    }

    fun reset() {
        leaveField()
        model.reset()
        focusAsked = true
    }

    fun showUncategorized() {
        leaveField()
        model.showUncategorized()
        focusAsked = true
    }

    fun setCategory(id: CategoryId?) {
        leaveField()
        model.setCategory(id)
    }

    /** Opens the field of the cell, or the form where only it changes the field; `false` — there is neither. */
    fun change(row: TableRow, field: EditField): Boolean {
        val id = row.operation?.id ?: return false
        when (access(row, field)) {
            EditAccess.Allowed -> when (field) {
                EditField.Payee, EditField.Amount -> editCell(row.key, field)
                EditField.Comment -> if (commentColumn) editCell(row.key, field) else askComment(row.key)
                EditField.Category, EditField.Date, EditField.Account, EditField.Tags -> return false
            }
            is EditAccess.InForm -> openForm(id)
            is EditAccess.None -> return false
        }
        return true
    }

    private fun editCell(key: String, field: EditField) {
        cancelOpening()
        if (!isListed(key)) return
        if (cardOverlays && card.shown != null) {
            // The card lies over the amounts. The focus leaves it first, or it would be taken back from the field.
            table.focus()
            card.close()
        }
        table.edit(key, columnOf(field))
    }

    private fun askComment(key: String) {
        cancelOpening()
        card.show(key)
        if (card.shown == key) commentAsked = key
    }

    private fun isListed(key: String): Boolean = (model.state.value as? TableUiState.Content)?.rows?.any { it.key == key } == true

    fun openForm(id: OperationId) {
        cancelOpening()
        card.show(FeedDetail.Edit(id).encode())
    }

    /**
     * What the keys act on, always the marked row: the one just clicked, what the card shows, without a card the current
     * one. A card opened from another card may show an operation the list does not have; while it has it, but another row
     * is still marked, the keys wait.
     */
    private fun target(): TableRow? {
        if (nothingChosen) return null
        awaited?.let { return row(it) }
        return when (val shown = FeedDetail.decode(card.shown)) {
            null -> table.current?.takeIf(::isListed)?.let(::row)
            is FeedDetail.Operation, is FeedDetail.Planned -> {
                val key = shown.encode()
                when {
                    !isListed(key) -> row(key)?.takeIf { reachable == filter?.let { key to it } }
                    table.current == key -> row(key)
                    else -> null
                }
            }
            is FeedDetail.Edit, FeedDetail.New, FeedDetail.Drafted, FeedDetail.Debt, is FeedDetail.Post -> null
        }
    }

    fun onShortcut(shortcut: MtShortcut): Boolean {
        // Whatever is open: the write it is pressed after may be the form's, and the next cell may be opening.
        if (shortcut == MtShortcut(Key.Z, command = true)) return edits.undoAfterWrites()
        // A key meant for the form must not act on the table; `target` has nothing for a form either.
        if (formOpen) return false
        if (menu != null || bulkAsk != null || table.editing != null || shortcut.shift) return false
        bulkKey(shortcut)?.let { return it }
        if (shortcut.command) {
            when (shortcut.key) {
                Key.F -> searchFocus.requestFocus()
                // There is no Del on the keyboard of a Mac. Backspace alone is what a field expects: it never deletes.
                Key.Backspace -> return deleteTarget()
                else -> return false
            }
            return true
        }
        when (shortcut.key) {
            Key.Slash -> searchFocus.requestFocus()
            Key.LeftBracket -> model.step(-1)
            Key.RightBracket -> model.step(1)
            Key.Enter -> change(target() ?: return false, EditField.Amount)
            Key.C -> target()?.let { openCategory(it, categoryAnchor(it.key)) } ?: return false
            Key.Delete -> return deleteTarget()
            else -> return false
        }
        return true
    }

    /** One press deletes one operation, however long the key is held. */
    private fun deleteTarget(): Boolean {
        if (heldDelete()) return true
        val operation = target()?.operation ?: return false
        delete(operation.id)
        return true
    }

    /** `true` — the key of this press has already deleted and is still down. */
    fun heldDelete(): Boolean {
        val held = pressRepeats ?: (deletePressedAt?.let { it.elapsedNow() < REPEAT_GAP } == true)
        pressRepeats = null
        deletePressedAt = TimeSource.Monotonic.markNow()
        return held
    }

    /**
     * Every key of the section, before anyone takes it. Where the platform does not mark a repeated press, the release
     * ends it; on a Mac the release of a key held with Cmd may not come, so that of Cmd counts too. A release that went
     * elsewhere is made up for by the time.
     */
    fun onAnyKey(event: KeyEvent) {
        val deletes = event.key == Key.Delete || event.key == Key.Backspace
        when {
            event.type == KeyEventType.KeyDown -> pressRepeats = if (deletes) event.isRepeat else null
            event.type == KeyEventType.KeyUp && (deletes || event.key in commandKeys) -> deletePressedAt = null
        }
    }

    /** The cell of the row while it is on screen, otherwise the field of the card. */
    private fun categoryAnchor(key: String): Rect {
        val cell = table.boundsOf(key, TableColumn.CATEGORY)?.takeIf { it.top >= tableArea.top && it.bottom <= tableArea.bottom }
        return cell?.takeUnless { cardOverlays && card.shown == key } ?: cardCategory ?: tableArea.topLeft.let { Rect(it, it) }
    }

    /** The table and the category field of the card, in window pixels. */
    var tableArea: Rect = Rect.Zero
    var cardCategory: Rect? = null

    fun delete(id: OperationId) {
        forget(setOf(id))
        edits.delete(id)
    }

    /** [planned] — marked rows that wait and cannot be deleted. */
    fun delete(ids: Set<OperationId>, planned: Int, release: () -> Unit) {
        forget(ids)
        edits.bulk.delete(ids, planned, release)
    }

    private fun forget(ids: Set<OperationId>) {
        cancelOpening()
        val detail = FeedDetail.decode(card.shown)
        if (detail != null && ids.any { detail.afterDelete(it) == null }) card.replace(null)
        nothingChosen = true
    }

    /** The record of the card is gone: deleted, skipped or posted elsewhere. */
    fun dismissCard() {
        val next = awaited
        nothingChosen = next == null
        card.replace(null)
        if (next != null) {
            cancelOpening()
            openCard(next)
        }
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
        if (!busy.add(shown)) return
        edits.post(
            key = occurrence.key,
            date = date,
            onForm = { openPostForm(occurrence) },
            onPosted = { id ->
                if (card.shown == shown) {
                    postedCard = FeedDetail.Operation(id).encode()
                    card.replace(postedCard)
                }
            },
        ).invokeOnCompletion { busy -= shown }
    }

    fun openPostForm(occurrence: PlannedOccurrence, editPlanned: Boolean = false) {
        cancelOpening()
        card.show(FeedDetail.Post(occurrence.key, editPlanned).encode())
    }

    fun skip(occurrence: PlannedOccurrence) {
        val shown = FeedDetail.Planned(occurrence.key).encode()
        if (!busy.add(shown)) return
        edits.skip(occurrence.key).invokeOnCompletion { busy -= shown }
    }

    /** A move to another card waits for the answer about unsaved text: nothing else may open meanwhile. */
    private val asking: Boolean get() = guard?.asking == true
}

/** Longer than the pause before a held key starts to repeat. */
private val REPEAT_GAP = 1.seconds

private const val FOLLOW_FRAMES = 5

private val ADDED_WAIT = 2.seconds

private val commandKeys = setOf(Key.MetaLeft, Key.MetaRight, Key.CtrlLeft, Key.CtrlRight)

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
internal fun rememberTableHost(card: MtCardState<String>, startMarks: Set<String> = emptySet()): TableHost {
    val model = koinViewModel<OperationsTableViewModel>()
    val edits = koinInject<OperationEdits>()
    val scope = rememberCoroutineScope()
    val doubleClick = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val table = rememberMtTableState(model.marks.ifEmpty { startMarks })
    val guard = LocalLeaveGuard.current
    val overlays = LocalWindowLayout.current.size?.cardOverlays == true
    val host = remember(model, edits, card, table, guard, scope) { TableHost(model, edits, card, table, guard, scope) }
    SideEffect {
        host.cardOverlays = overlays
        host.doubleClickMillis = doubleClick
    }
    return host
}
