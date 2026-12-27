package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtCardState
import app.moneta.core.designsystem.component.MtListDetailPlaceholder
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtShortcuts
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.component.shortcutOf
import app.moneta.core.designsystem.table.MtRowKind
import app.moneta.core.designsystem.table.MtTable
import app.moneta.core.designsystem.table.MtTableGesture
import app.moneta.core.designsystem.table.rememberMtTableState
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.BudgetRow
import app.moneta.feature.budget.state.BudgetRowKey
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.budgetRows
import app.moneta.feature.budget.state.rowsOf
import app.moneta.feature.budget.ui.BudgetSheet
import app.moneta.feature.budget.ui.InfoPlate
import app.moneta.feature.budget.ui.TREE_NOTICE
import app.moneta.feature.budget.ui.WarningsPlate
import app.moneta.feature.budget.ui.beforeStartText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.budget.state.AllocationInput
import app.moneta.feature.budget.state.EnvelopeMover
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.quickAmountsOf
import app.moneta.feature.budget.ui.overspentName
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.LocalDate
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlin.time.TimeSource
import kotlinx.datetime.YearMonth

/** The user picks the row by them: see `moved`. */
private val CHOOSING_KEYS = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.MoveHome, Key.MoveEnd, Key.PageUp, Key.PageDown, Key.Enter, Key.NumPadEnter, Key.F2,
)

private val ARROW_KEYS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.Enter)

/** The month of a wide window: the table with «Распределено» edited in place, the strip over it and the card beside. */
@Composable
internal fun WideBudget(
    state: BudgetUiState.Ready,
    currentMonth: YearMonth,
    tableViewModel: BudgetTableViewModel,
    card: MtCardState<BudgetSheet>,
    selectedMonth: StateFlow<YearMonth>,
    onOpenOperation: (OperationId) -> Unit,
    onPostRecurring: (RecurringOperationId, LocalDate) -> Unit,
    snackbar: SnackbarHostState,
    collapsed: Set<String>,
    onToggleGroup: (CategoryId) -> Unit,
    treeNoticeShown: Boolean,
    onDismissTreeNotice: () -> Unit,
    onBack: (() -> Unit)?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenUncategorized: () -> Unit,
    onNewCategory: () -> Unit,
    onEditCategories: () -> Unit,
    onOpenOperations: (CategoryId, YearMonth) -> Unit,
    initialPast: Boolean = false,
    initialEditing: Pair<CategoryId, String>? = null,
    initialMenu: CategoryId? = null,
    initialTake: CategoryId? = null,
    timeSource: TimeSource = TimeSource.Monotonic,
) {
    val size = LocalWindowLayout.current.size ?: return
    var pastChosen by rememberSaveable { mutableStateOf(initialPast) }
    val past = pastChosen && !state.isBeforeStart
    val table = rememberMtTableState<BudgetRowKey>()
    var pending by remember { mutableStateOf<PendingEntry?>(null) }
    // The press of Esc dropped what was waiting: its release must not go on as «back».
    var escapeTaken by remember { mutableStateOf(false) }
    // Enter has only moved the cursor from a gone row: the amount typed on by heart would land in the row it came to.
    // No amount is taken until the user chooses again by an arrow, Enter or a click.
    var moved by remember { mutableStateOf(false) }
    // Empty own money of a group opens under its row once that row is current, or for its own cursor or field, and stays for
    // the month: a row that came and went with the cursor would move the one under the pointer.
    var openedBefore by remember(state.month) { mutableStateOf(emptySet<CategoryId>()) }
    fun ownOf(key: BudgetRowKey?) = (key as? BudgetRowKey.Envelope)?.id
    val openedOwn = openedBefore +
        listOfNotNull(
            (table.current as? BudgetRowKey.Group)?.id,
            ownOf(table.current),
            ownOf(table.editing?.key),
            ownOf(pending?.key),
        )
    SideEffect { openedBefore = openedOwn }
    val rows = remember(state, collapsed, currentMonth, openedOwn, past) { budgetRows(state, collapsed, currentMonth, openedOwn, past) }
    val latestRows by rememberUpdatedState(rows)
    val latestState by rememberUpdatedState(state)
    val digits = CurrencyMinorUnits.of(state.mainCurrency)
    val columnsState = remember(state.month, state.past, currentMonth, state.isBeforeStart, digits) {
        ColumnsState(
            month = state.month,
            past = state.past.map { it.month },
            counted = state.past.filter { it.month < currentMonth && it.hasSpending }.map { it.month },
            beforeStart = state.isBeforeStart,
            digits = digits,
        )
    }
    // A category can have no envelope in the month.
    fun nameOf(id: CategoryId): String = latestState.envelopes.firstOrNull { it.categoryId == id }?.let(::overspentName)
        ?: latestState.names.categories[id].orEmpty()

    fun write(row: BudgetRow, month: YearMonth, input: AllocationInput) {
        val id = (row.key as? BudgetRowKey.Envelope)?.id ?: return
        tableViewModel.write(id, nameOf(id), month, input)
    }
    val columns = budgetColumns(size, past, columnsState, ::write) { row, text ->
        val id = (row.key as? BudgetRowKey.Envelope)?.id ?: return@budgetColumns
        tableViewModel.notWritten(notWrittenText(listOf(nameOf(id) to text)))
    }
    val hasField = columns.any { it.key == ALLOCATED_COLUMN }
    val coverButton = remember { FocusRequester() }
    val fillButton = remember { FocusRequester() }
    val canFill = remember(state) { state.canEdit && canFillAsLastMonth(state) }

    /** Ends the field before anything changes what it belongs to: the text is written where it was typed. */
    fun leaveCell() {
        table.finishEditor()
    }

    /** The month chosen is not on the screen yet, or what was typed on the way to it is not in its place. */
    fun awaiting(): Boolean = pending != null || selectedMonth.value != latestState.month

    val pause = remember(timeSource) { ActionPause(timeSource) }

    /**
     * A change of money from the strip, a card or a menu. It belongs to the month on the screen: none while another one
     * is on its way. One of a card or a menu also waits out [paused] after the one before; the bulk ones are counted
     * anew each time and may come again at once.
     */
    fun changing(paused: Boolean = true, action: () -> Unit) {
        if (awaiting() || paused && !pause.take()) return
        leaveCell()
        action()
        table.focus()
    }

    fun leaving(action: () -> Unit) {
        leaveCell()
        action()
        table.focus()
    }

    fun show(sheet: BudgetSheet) = leaving { card.show(sheet) }

    /** The card beside the table follows the cursor. */
    fun follow(key: BudgetRowKey) {
        if (size == WideSize.Compact) return
        when (key) {
            is BudgetRowKey.Group -> card.show(BudgetSheet.Envelope(key.id))
            is BudgetRowKey.Envelope -> card.show(BudgetSheet.Envelope(key.id))
            BudgetRowKey.Total -> card.replace(null)
            BudgetRowKey.Uncategorized -> Unit
        }
    }

    fun toggle(key: BudgetRowKey?) {
        val id = (key as? BudgetRowKey.Group)?.id ?: return
        leaveCell()
        openedBefore = openedBefore - id
        onToggleGroup(id)
    }

    fun edit(key: BudgetRowKey, typed: String = "") {
        if (!awaiting()) table.edit(key, ALLOCATED_COLUMN, typed)
    }

    /** Where Enter starts without a current row. */
    fun startKey(rows: List<BudgetRow>): BudgetRowKey? {
        val listed = rows.filter { it.editable }.mapNotNull { (it.key as? BudgetRowKey.Envelope)?.id }.toSet()
        return AllocateEditor.startFocus(rowsOf(latestState).filter { it.categoryId in listed })?.let(BudgetRowKey::Envelope)
    }

    fun startEdit() {
        startKey(latestRows)?.let { edit(it) }
    }

    fun currentRow(): BudgetRow? = latestRows.firstOrNull { it.key == table.current }

    fun startsAmount(typed: Char?) = typed != null && typed in AMOUNT_STARTS

    fun actionOf(shortcut: MtShortcut, typed: Char?): BudgetKeyAction? {
        if (moved && !shortcut.command && startsAmount(typed)) return BudgetKeyAction.Swallow
        val row = currentRow()
        return budgetKey(shortcut, typed, row, gone = row == null && table.current != null)
    }

    fun perform(action: BudgetKeyAction?): Boolean {
        when (action) {
            null -> return false
            is BudgetKeyAction.Edit -> currentRow()?.let { edit(it.key, action.typed) }
            BudgetKeyAction.StartEdit -> startEdit()
            // The table does not report a cursor put by the caller.
            BudgetKeyAction.SelectStart -> startKey(latestRows)?.let {
                moved = true
                table.select(it)
                follow(it)
            }
            BudgetKeyAction.ToggleFold -> toggle(table.current)
            BudgetKeyAction.OpenUncategorized -> onOpenUncategorized()
            BudgetKeyAction.PreviousMonth -> if (pending == null) leaving(onPrevious)
            BudgetKeyAction.NextMonth -> if (pending == null) leaving(onNext)
            // What waits for its month is the last thing typed: nothing older is taken back over it.
            BudgetKeyAction.Undo -> pending?.undo() ?: return tableViewModel.undoAfterWrites()
            BudgetKeyAction.Swallow -> Unit
        }
        return true
    }

    /**
     * A key while the chosen month is on its way, before the table sees it: what would type an amount is kept for it.
     * The rules are those of [PendingEntry].
     */
    fun hold(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown || table.editing != null) return false
        val held = pending
        val shortcut = shortcutOf(event)
        val char = event.utf16CodePoint.takeIf { it in 32..0xFFFE && it != 127 }?.toChar()
        when {
            event.key == Key.Escape -> {
                pending = null
                escapeTaken = held != null
                return escapeTaken
            }
            shortcut?.command == true -> return perform(actionOf(shortcut, null))
            held != null -> held.press(event.key, char, event.isShiftPressed)
            moved && startsAmount(char) -> Unit
            else -> pending = (if (hasField) PendingEntry.start(selectedMonth.value, table.current, event.key, char) else null)
                ?: return perform(shortcut?.let { actionOf(it, char) })
        }
        return true
    }

    fun resolve(held: PendingEntry, abandoned: Boolean): PendingOutcome {
        // The row the typing stands in is one in edit: its field needs it listed.
        fun rowsFor(key: BudgetRowKey?) =
            budgetRows(latestState, collapsed, currentMonth, openedOwn + listOfNotNull(ownOf(key)), past)
        return held.resolve(startKey(rowsFor(held.key)), digits, abandoned, ::rowsFor)
    }

    fun tellUnwritten(unwritten: List<Unwritten>) {
        // A text erased to nothing is not an amount to miss.
        val typed = unwritten.filter { it.text.isNotEmpty() }
        if (typed.isEmpty()) return
        val names = typed.map { (row, text, key) ->
            val id = (key as? BudgetRowKey.Envelope)?.id
            (if (id != null) nameOf(id) else row?.name) to text
        }
        tableViewModel.notWritten(notWrittenText(names))
    }

    /** The month has come: what was typed on the way is written and the field opens where the typing stopped. */
    fun replay(held: PendingEntry) {
        val outcome = resolve(held, abandoned = false)
        outcome.writes.forEach { (row, input) -> write(row, latestState.month, input) }
        val open = outcome.open
        if (open != null) table.edit(open.key, ALLOCATED_COLUMN, outcome.openText)
        // The column may have left the table while the month was on its way.
        val closed = open != null && table.editing == null && outcome.openText.isNotEmpty()
        tellUnwritten(outcome.unwritten + listOfNotNull(if (closed) Unwritten(open, outcome.openText) else null))
    }
    // Another section or a narrower window before the month came.
    DisposableEffect(Unit) {
        onDispose { pending?.let { tellUnwritten(resolve(it, abandoned = true).unwritten) } }
    }
    LaunchedEffect(state.month, pending) {
        val held = pending ?: return@LaunchedEffect
        if (state.month != held.month) return@LaunchedEffect
        // A frame for the table to take the rows of the month.
        withFrameNanos {}
        replay(held)
        pending = null
    }

    MtShortcuts { shortcut ->
        if (shortcut.key in CHOOSING_KEYS) moved = false
        // Here the focus is elsewhere or the table did not want the key.
        if (!shortcut.command && shortcut.key in ARROW_KEYS) {
            table.focus()
            true
        } else {
            perform(actionOf(shortcut, null))
        }
    }
    LaunchedEffect(tableViewModel) { tableViewModel.messages.collect { snackbar.showSnackbar(it) } }
    // The budget has nothing to do with marks, and the table cannot be told so.
    LaunchedEffect(table.marked) { if (table.marked.isNotEmpty()) table.clearMarks() }
    LaunchedEffect(Unit) {
        // A frame for the rows to be there.
        withFrameNanos {}
        if (initialEditing == null) {
            table.focus()
        } else {
            val key = BudgetRowKey.Envelope(initialEditing.first)
            // The table knows its cells only after its first layout.
            while (table.boundsOf(key, ALLOCATED_COLUMN) == null) withFrameNanos {}
            edit(key, initialEditing.second)
        }
    }

    // The row whose menu is open and where, and the envelope whose card is asked to expand «Взять из…».
    var menu by remember { mutableStateOf<Pair<CategoryId, Offset>?>(null) }
    var takeFor by remember { mutableStateOf(initialTake) }
    // A menu belongs to the month it was asked in.
    LaunchedEffect(state.month) { menu = null }
    val take = TakeRequest(takeFor) { takeFor = null }
    val actions = CardActions(
        write = { envelope, input ->
            // An addition goes only over the amount it was offered for.
            val shown = envelope.allocated.total.takeIf { input is AllocationInput.Add }
            changing { tableViewModel.write(envelope.categoryId, overspentName(envelope), latestState.month, input, shown) }
        },
        move = { from, to, amount ->
            changing {
                tableViewModel.move(
                    (from.end as? MoveEnd.Envelope)?.categoryId,
                    (to.end as? MoveEnd.Envelope)?.categoryId,
                    latestState.month,
                    amount,
                    "${from.name} \u2192 ${to.name} \u00B7 ${AllocateEditor.plain(amount)}",
                )
            }
        },
        release = { envelope -> changing { tableViewModel.release(envelope.categoryId, envelope.name) } },
        coverAll = { changing(paused = false) { tableViewModel.coverAll(latestState.month) } },
        show = { show(it) },
        openOperation = { leaveCell(); onOpenOperation(it) },
        openTable = { leaveCell(); onOpenOperations(it, latestState.month) },
        postRecurring = { id, date -> leaveCell(); onPostRecurring(id, date) },
    )
    LaunchedEffect(Unit) {
        val id = initialMenu ?: return@LaunchedEffect
        // The table knows its cells only after its first layout.
        var cell = table.boundsOf(BudgetRowKey.Envelope(id), NAME_COLUMN)
        while (cell == null) {
            withFrameNanos {}
            cell = table.boundsOf(BudgetRowKey.Envelope(id), NAME_COLUMN)
        }
        menu = id to cell.center
    }
    val arrowWidth = with(LocalDensity.current) { denseHeight(24.dp).toPx() }
    // A press anywhere in the card is a click elsewhere for the field.
    val leaveOnPress = Modifier.pointerInput(table) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) leaveCell()
            }
        }
    }
    MtCardLayout(
        state = card,
        main = {
            Column(Modifier.fillMaxSize()) {
                BudgetHeader(
                    month = state.month,
                    past = past.takeUnless { state.isBeforeStart },
                    onBack = onBack,
                    onPrevious = { if (pending == null) leaving(onPrevious) },
                    onNext = { if (pending == null) leaving(onNext) },
                    onTogglePast = { leaving { pastChosen = !pastChosen } },
                    onNewCategory = { leaveCell(); onNewCategory() },
                    onEditCategories = { leaveCell(); onEditCategories() },
                )
                if (state.warnings.isNotEmpty() || treeNoticeShown || state.isBeforeStart) {
                    Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)) {
                        if (state.isBeforeStart) InfoPlate(beforeStartText(state.startMonth), inset = 0.dp)
                        if (state.warnings.isNotEmpty()) WarningsPlate(state.warnings)
                        if (treeNoticeShown) {
                            InfoPlate(TREE_NOTICE, inset = 0.dp, actionLabel = "Понятно", onAction = onDismissTreeNotice)
                        }
                    }
                }
                FreeStrip(
                    state = state,
                    coverRequester = coverButton,
                    fillRequester = fillButton,
                    canFill = canFill,
                    onOpenFree = { show(BudgetSheet.Free) },
                    onOpenOverspent = {
                        val single = state.overspent.singleOrNull()
                        show(if (single != null) BudgetSheet.Envelope(single.categoryId) else BudgetSheet.Overspent)
                    },
                    onCover = { changing(paused = false) { tableViewModel.coverAll(state.month) } },
                    onFill = { changing(paused = false) { tableViewModel.fillAsLastMonth(state.month) } },
                    onOpenUncategorized = { leaveCell(); onOpenUncategorized() },
                    onOpenExpected = { show(BudgetSheet.Expected) },
                )
                MtTable(
                    rows = rows,
                    key = { it.key },
                    columns = columns,
                    state = table,
                    rowDescription = { it.name },
                    modifier = Modifier.weight(1f)
                        // The text of the table starts under the header and the strip.
                        .padding(start = 10.dp)
                        .onPreviewKeyEvent {
                            // Before the key does its work: the Enter that moves the cursor sets it again.
                            if (it.type == KeyEventType.KeyDown && it.key in CHOOSING_KEYS) moved = false
                            if (escapeTaken && it.key == Key.Escape && it.type == KeyEventType.KeyUp) {
                                escapeTaken = false
                                true
                            } else {
                                awaiting() && hold(it)
                            }
                        }
                        // Shift+Tab goes to the buttons of the strip, not to the links under it.
                        .focusProperties {
                            if (canFill) previous = fillButton else if (state.overspent.isNotEmpty()) previous = coverButton
                        },
                    kind = { if (it.key == BudgetRowKey.Total || it.collapsed != null) MtRowKind.Group else MtRowKind.Row },
                    onCurrent = ::follow,
                    onHit = { hit ->
                        val row = latestRows.firstOrNull { it.key == hit.key }
                        moved = false
                        when {
                            row == null -> Unit
                            // While the month is on its way a click, a menu one too, only moves the typing to the row.
                            pending != null -> pending?.click(row.key)
                            hit.gesture == MtTableGesture.Menu -> {
                                val id = (row.key as? BudgetRowKey.Envelope)?.id
                                if (id != null && !awaiting()) {
                                    leaveCell()
                                    menu = id to hit.at
                                }
                            }
                            hit.key == BudgetRowKey.Uncategorized -> onOpenUncategorized()
                            hit.column == ALLOCATED_COLUMN && row.editable -> edit(row.key)
                            row.collapsed != null && hit.column == NAME_COLUMN && hit.at.x - hit.cell.left < arrowWidth -> toggle(row.key)
                            else -> when (val key = row.key) {
                                is BudgetRowKey.Group -> card.show(BudgetSheet.Envelope(key.id))
                                is BudgetRowKey.Envelope -> card.show(BudgetSheet.Envelope(key.id))
                                else -> card.replace(null)
                            }
                        }
                    },
                    onKey = { event ->
                        val typed = event.utf16CodePoint.takeIf { it in 32..0xFFFE }?.toChar()
                        shortcutOf(event)?.let { perform(actionOf(it, typed)) } == true
                    },
                )
            }
        },
        card = { item -> Box(leaveOnPress) { WideCard(item, state, currentMonth, actions, card::close, take) } },
        // Nothing chosen beside the table — the breakdown of «Свободно»; before the start there is none.
        empty = {
            if (state.free != null) {
                Box(leaveOnPress) { FreeCard(state, onClose = null) }
            } else {
                MtListDetailPlaceholder("Выберите конверт")
            }
        },
    )
    val opened = menu
    if (opened != null) {
        val (id, at) = opened
        val key = BudgetRowKey.Envelope(id)
        val row = rows.firstOrNull { it.key == key }
        val envelope = state.envelopes.firstOrNull { it.categoryId == id }
        val quick = quickAmountsOf(state, id, currentMonth)
        val edit: (() -> Unit)? = if (row?.editable == true && hasField) ({ edit(key) }) else null
        val available = envelope?.available?.total
        val takes = state.canEdit && available != null && !(envelope.archived && available.amountMinor >= 0) &&
            EnvelopeMover.find(EnvelopeMover.ends(state), MoveEnd.Envelope(id)) != null
        val takeFrom: (() -> Unit)? = if (takes) {
            {
                takeFor = id
                show(BudgetSheet.Envelope(id))
            }
        } else {
            null
        }
        val openCard: (() -> Unit)? = if (size == WideSize.Compact) ({ show(BudgetSheet.Envelope(id)) }) else null
        if (envelope == null || edit == null && quick.isEmpty() && takeFrom == null && openCard == null) {
            // Nothing to offer: not kept for a later month or view that would have something.
            SideEffect { menu = null }
        } else {
            RowMenu(
                at = at,
                quick = quick,
                onQuick = { actions.write(envelope, it.input) },
                onEdit = edit,
                onTake = takeFrom,
                onOpenCard = openCard,
                onDismiss = {
                    menu = null
                    table.focus()
                },
            )
        }
    }
}
