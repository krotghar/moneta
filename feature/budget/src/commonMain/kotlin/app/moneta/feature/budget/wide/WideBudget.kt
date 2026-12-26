package app.moneta.feature.budget.wide

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.budgetRows
import app.moneta.feature.budget.state.rowsOf
import app.moneta.feature.budget.ui.BudgetSheet
import app.moneta.feature.budget.ui.InfoPlate
import app.moneta.feature.budget.ui.TREE_NOTICE
import app.moneta.feature.budget.ui.WarningsPlate
import app.moneta.feature.budget.ui.beforeStartText
import kotlinx.datetime.YearMonth

private val ARROW_KEYS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.Enter)

/** The month of a wide window: the table with «Распределено» edited in place, the strip over it and the card beside. */
@Composable
internal fun WideBudget(
    state: BudgetUiState.Ready,
    currentMonth: YearMonth,
    tableViewModel: BudgetTableViewModel,
    card: MtCardState<BudgetSheet>,
    cardContent: @Composable (BudgetSheet) -> Unit,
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
    initialPast: Boolean = false,
    initialEditing: Pair<CategoryId, String>? = null,
) {
    val size = LocalWindowLayout.current.size ?: return
    var pastChosen by rememberSaveable { mutableStateOf(initialPast) }
    val past = pastChosen && !state.isBeforeStart
    val table = rememberMtTableState<BudgetRowKey>()
    // The own money of a group is listed while the group or its own row is current, the row in edit first of all.
    val current = table.editing?.key ?: table.current
    val rows = remember(state, collapsed, currentMonth, current) { budgetRows(state, collapsed, currentMonth, current) }
    val latestRows by rememberUpdatedState(rows)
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
    val columns = budgetColumns(size, past, columnsState) { row, month, input ->
        val id = (row.key as? BudgetRowKey.Envelope)?.id ?: return@budgetColumns
        val group = state.groups.firstOrNull { it.categoryId == id && it.hasSubcategories }
        val own = state.envelopes.any { it.categoryId == id && it.role == EnvelopeRole.Pool }
        tableViewModel.write(id, if (own && group != null) "${group.name} \u00B7 свои деньги" else row.name, month, input)
    }
    val coverButton = remember { FocusRequester() }
    val fillButton = remember { FocusRequester() }
    val canFill = remember(state) { state.canEdit && canFillAsLastMonth(state) }

    /** Ends the field before anything changes what it belongs to: the text is written where it was typed. */
    fun leaveCell() {
        if (table.editing == null) return
        table.focus()
        if (table.editing != null) table.closeEditor()
    }

    fun leaving(action: () -> Unit) {
        leaveCell()
        action()
        table.focus()
    }

    fun show(sheet: BudgetSheet) = leaving { card.show(sheet) }

    fun toggle(key: BudgetRowKey?) {
        val id = (key as? BudgetRowKey.Group)?.id ?: return
        leaveCell()
        onToggleGroup(id)
    }

    fun edit(key: BudgetRowKey, typed: String = "") = table.edit(key, ALLOCATED_COLUMN, typed)

    fun startEdit() {
        val listed = latestRows.filter { it.editable }.mapNotNull { (it.key as? BudgetRowKey.Envelope)?.id }.toSet()
        AllocateEditor.startFocus(rowsOf(state).filter { it.categoryId in listed })?.let { edit(BudgetRowKey.Envelope(it)) }
    }

    fun currentRow(): BudgetRow? = latestRows.firstOrNull { it.key == table.current }

    fun perform(action: BudgetKeyAction?): Boolean {
        when (action) {
            null -> return false
            is BudgetKeyAction.Edit -> currentRow()?.let { edit(it.key, action.typed) }
            BudgetKeyAction.StartEdit -> startEdit()
            BudgetKeyAction.ToggleFold -> toggle(table.current)
            BudgetKeyAction.OpenUncategorized -> onOpenUncategorized()
            BudgetKeyAction.PreviousMonth -> leaving(onPrevious)
            BudgetKeyAction.NextMonth -> leaving(onNext)
            BudgetKeyAction.Undo -> return tableViewModel.undoAfterWrites()
            BudgetKeyAction.Swallow -> Unit
        }
        return true
    }

    MtShortcuts { shortcut ->
        // Here the focus is elsewhere or the table did not want the key.
        if (!shortcut.command && shortcut.key in ARROW_KEYS) {
            table.focus()
            true
        } else {
            perform(budgetKey(shortcut, null, currentRow()))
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
                    onPrevious = { leaving(onPrevious) },
                    onNext = { leaving(onNext) },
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
                    onCover = { leaving { tableViewModel.coverAll(state.month) } },
                    onFill = { leaving { tableViewModel.fillAsLastMonth(state.month) } },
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
                        // Shift+Tab goes to the buttons of the strip, not to the links under it.
                        .focusProperties {
                            if (canFill) previous = fillButton else if (state.overspent.isNotEmpty()) previous = coverButton
                        },
                    kind = { if (it.key == BudgetRowKey.Total || it.collapsed != null) MtRowKind.Group else MtRowKind.Row },
                    onCurrent = { key ->
                        if (size != WideSize.Compact) {
                            when (key) {
                                is BudgetRowKey.Group -> card.show(BudgetSheet.Envelope(key.id))
                                is BudgetRowKey.Envelope -> card.show(BudgetSheet.Envelope(key.id))
                                BudgetRowKey.Total -> card.replace(null)
                                BudgetRowKey.Uncategorized -> Unit
                            }
                        }
                    },
                    onHit = { hit ->
                        val row = latestRows.firstOrNull { it.key == hit.key }
                        when {
                            row == null || hit.gesture == MtTableGesture.Menu -> Unit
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
                        shortcutOf(event)?.let { perform(budgetKey(it, typed, currentRow())) } == true
                    },
                )
            }
        },
        card = { item -> Box(leaveOnPress) { cardContent(item) } },
        // Nothing chosen beside the table — the breakdown of «Свободно»; before the start there is none.
        empty = {
            if (state.free != null) {
                Box(leaveOnPress) { cardContent(BudgetSheet.Free) }
            } else {
                MtListDetailPlaceholder("Выберите конверт")
            }
        },
    )
}
