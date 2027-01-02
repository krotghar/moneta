package app.moneta.feature.budget.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetWarning
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtFormSheet
import app.moneta.core.designsystem.component.MtSkeleton
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.component.SheetWideStyle
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.EnvelopeRow
import app.moneta.core.designsystem.component.BudgetAlertRow
import app.moneta.core.designsystem.component.BudgetAlertTone
import app.moneta.core.designsystem.component.TreeLine
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFullScreenDialog
import app.moneta.core.designsystem.component.ToAssign
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.content.MtEmpty
import app.moneta.core.designsystem.text.countLabel
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import kotlinx.datetime.LocalDate
import app.moneta.feature.budget.state.AllocateBulk
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.AllocateUiState
import app.moneta.feature.budget.state.AllocateViewModel
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.feature.budget.state.EnvelopeGroupUi
import app.moneta.feature.budget.state.EnvelopeMove
import app.moneta.feature.budget.state.EnvelopeEditor
import app.moneta.feature.budget.state.EnvelopeMover
import app.moneta.feature.budget.state.MoveIntent
import app.moneta.feature.budget.state.DetailAction
import app.moneta.feature.budget.state.DetailActionKind
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeSection
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.envelopeSections
import app.moneta.feature.budget.state.LastMonth
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.lastMonth
import app.moneta.feature.budget.state.monthSpent
import app.moneta.feature.budget.state.rowsOf
import app.moneta.feature.budget.wide.BudgetHeader
import app.moneta.feature.budget.wide.WideBudget
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import kotlin.time.TimeSource

/** Breakdown sheet opened over the month. */
internal sealed interface BudgetSheet {
    data object Free : BudgetSheet
    data object Expected : BudgetSheet
    data class Envelope(val categoryId: CategoryId) : BudgetSheet

    /** The envelopes below zero, when there are several of them (8.6). */
    data object Overspent : BudgetSheet
}

/** Before the start of the budget there is no «Свободно»: the card then shows envelopes only. */
internal fun cardSheet(selected: BudgetSheet?, hasFree: Boolean): BudgetSheet? =
    selected?.takeIf { hasFree || it is BudgetSheet.Envelope }

/** The chosen breakdown as the card sees it: what it cannot show in this month stays chosen for another one. */
private class CardSheetState(
    private val selected: MutableState<BudgetSheet?>,
    private val hasFree: State<Boolean>,
) : MutableState<BudgetSheet?> {
    override var value: BudgetSheet?
        get() = cardSheet(selected.value, hasFree.value)
        set(value) {
            selected.value = value
        }

    override fun component1(): BudgetSheet? = value

    override fun component2(): (BudgetSheet?) -> Unit = { value = it }
}

/** Budget of a month with the amount edit and breakdown sheets on top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BudgetScreen(
    viewModel: BudgetViewModel,
    currentMonth: YearMonth,
    allocateViewModel: @Composable (YearMonth) -> AllocateViewModel,
    tableViewModel: @Composable () -> BudgetTableViewModel,
    initialSheet: BudgetSheet? = null,
    initialEdit: EnvelopeEdit? = null,
    initialMove: EnvelopeMove? = null,
    initialAllocate: YearMonth? = null,
    initialAllocateFocus: CategoryId? = null,
    initialMonthPicker: Boolean = false,
    initialQuietOpen: Boolean = false,
    initialCollapsed: Set<CategoryId> = emptySet(),
    /** Wide window only: the past months shown, a cell opened with the text typed. */
    initialPast: Boolean = false,
    initialEditing: Pair<CategoryId, String>? = null,
    /** Wide window only: the menu of a row opened, «Взять из другого конверта» of a card expanded. */
    initialMenu: CategoryId? = null,
    initialTake: CategoryId? = null,
    /** Wide window only: measures the pause between two actions on money. */
    timeSource: TimeSource = TimeSource.Monotonic,
    onBack: (() -> Unit)? = null,
    onOpenOperation: (OperationId) -> Unit = {},
    onPostRecurring: (RecurringOperationId, LocalDate) -> Unit = { _, _ -> },
    onNewCategory: () -> Unit = {},
    onOpenUncategorized: () -> Unit = {},
    onOpenCurrency: () -> Unit = {},
    onEditCategories: () -> Unit = {},
    /** Wide window only. */
    onOpenOperations: (CategoryId, YearMonth) -> Unit = { _, _ -> },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wide = isWideLayout()
    // On a wide window the breakdown opens in the card ([selected]); [sheet] is then only one over the edit.
    var sheet by rememberSaveable(saver = BudgetSheetStateSaver) { mutableStateOf(initialSheet.takeIf { !wide }) }
    val selected = rememberSaveable(saver = BudgetSheetStateSaver) { mutableStateOf(initialSheet.takeIf { wide }) }
    val hasFree = rememberUpdatedState((state as? BudgetUiState.Ready)?.free != null)
    val card = rememberMtCardState(remember(selected) { CardSheetState(selected, hasFree) })
    fun show(shown: BudgetSheet) {
        if (wide) card.show(shown) else sheet = shown
    }
    var edit by rememberSaveable(saver = EnvelopeEditStateSaver) { mutableStateOf(initialEdit) }
    var move by rememberSaveable(saver = EnvelopeMoveStateSaver) { mutableStateOf(initialMove) }
    var allocate by rememberSaveable(saver = AllocateMonthStateSaver) { mutableStateOf(initialAllocate) }
    // A breakdown sheet open when the window widens moves to the detail column (one over the edit or the move stays).
    LaunchedEffect(wide) {
        val open = sheet
        if (wide && open != null && edit == null && move == null) {
            card.replace(open)
            sheet = null
        }
    }
    // Collapsed sections of the list: one flag for all months.
    var quietOpen by rememberSaveable { mutableStateOf(initialQuietOpen) }
    // Collapsed groups (ids, comma-separated): one set for all months, everything is expanded by default.
    var collapsedGroups by rememberSaveable { mutableStateOf(initialCollapsed.joinToString(",") { it.value.toString() }) }
    var monthPicker by rememberSaveable { mutableStateOf(initialMonthPicker) }
    // Set while the amount is being saved, so a second ✓ cannot write it twice.
    var saving by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.errors.collect {
            saving = false
            snackbar.showSnackbar("Не получилось: ${it.message.orEmpty()}")
        }
    }
    fun closeEdit() {
        edit = null
        saving = false
    }
    fun closeMove() {
        move = null
        saving = false
    }
    fun saveMove(from: MoveEnd, to: MoveEnd, amount: Money) {
        val month = move?.month ?: return
        if (saving) return
        saving = true
        viewModel.move((from as? MoveEnd.Envelope)?.categoryId, (to as? MoveEnd.Envelope)?.categoryId, month, amount) {
            // A move from the card over the amount is done with both of them, what was typed there is not written.
            if (edit != null) sheet = null
            closeMove()
            closeEdit()
        }
    }
    fun save(categoryId: CategoryId, amount: Money) {
        val month = edit?.month ?: return
        if (saving) return
        saving = true
        viewModel.setAllocated(categoryId, month, amount, ::closeEdit)
    }

    val listState = rememberLazyListState()
    val ready = state as? BudgetUiState.Ready
    // The edges of the switch of a narrow window; the wide header takes no edges yet.
    val months = viewModel.months.collectAsStateWithLifecycle().value
    // The writes with «Вернуть»: all of the month table, and «Покрыть все» of a phone.
    val writes = tableViewModel()
    val tables = writes.takeIf { wide }
    LaunchedEffect(writes) { writes.phoneMessages.collect { snackbar.showSnackbar(it) } }
    // Kept above the sheet: an operation opened from a card comes back to its place in it.
    val cardList = rememberSaveable(sheet?.toString(), saver = LazyListState.Saver) { LazyListState() }
    // Opens the amount edit of the envelope.
    fun openEdit(categoryId: CategoryId) {
        val month = ready?.month ?: return
        // No envelope (an archived parent of a group): its breakdown says so.
        val envelope = ready.envelopes.firstOrNull { it.categoryId == categoryId } ?: run {
            show(BudgetSheet.Envelope(categoryId))
            return
        }
        val start = envelope.allocated.total
        edit = EnvelopeEdit(categoryId, month, AllocateEditor.seed(start, CurrencyMinorUnits.of(start.currency)))
    }
    // A breakdown in a sheet or in the detail column: [open] shows another one in the same place, [close] removes it after
    // an action, [leave] before the edit or the move opens (the column stays).
    val sheetContent: @Composable (
        budget: BudgetUiState.Ready,
        openSheet: BudgetSheet,
        open: (BudgetSheet) -> Unit,
        close: () -> Unit,
        leave: () -> Unit,
    ) -> Unit = { budget, openSheet, open, close, leave ->
        when (openSheet) {
            BudgetSheet.Free -> FreeSheet(budget, cardList, onOpenOperation)
            BudgetSheet.Expected -> ExpectedSheet(budget, onOpenOperation, onPostRecurring, list = cardList)
            BudgetSheet.Overspent -> OverspentSheet(
                budget,
                onOpen = {
                    leave()
                    move = EnvelopeMover.open(budget, it, MoveIntent.Cover)
                },
                onCoverAll = {
                    close()
                    writes.coverAll(budget.month, onPhone = true)
                },
            )
            is BudgetSheet.Envelope -> {
                val id = openSheet.categoryId
                fun moveFor(intent: MoveIntent, fromFree: Boolean = false) {
                    // Over the amount the card stays under the move: closed unsaved, it comes back.
                    if (edit == null) leave()
                    move = EnvelopeMover.open(budget, id, intent, fromFree)
                }
                val act: (DetailAction) -> Unit = { action ->
                    when (action.kind) {
                        DetailActionKind.CoverFromFree -> moveFor(MoveIntent.Cover, fromFree = true)
                        DetailActionKind.Take -> moveFor(MoveIntent.Take)
                        DetailActionKind.Give -> moveFor(MoveIntent.Give)
                        DetailActionKind.Edit -> {
                            leave()
                            openEdit(id)
                        }
                        DetailActionKind.ReturnRest -> viewModel.releaseToFree(id) {
                            close()
                            closeEdit()
                        }
                    }
                }
                DetailsSheet(
                    state = budget,
                    categoryId = id,
                    current = currentMonth,
                    list = cardList,
                    onAction = act.takeIf { move == null },
                    overAmount = edit != null,
                    onOpen = { open(BudgetSheet.Envelope(it)) },
                    onOpenOperation = onOpenOperation,
                    onPostRecurring = onPostRecurring,
                )
            }
        }
    }
    // Before the sheets of the screen: the amount of a group edited from «Распределить» lies over its dialog.
    // The wide table does all of «Распределить»; the screen writes at once, so nothing is lost by closing it.
    if (ready != null && allocate == ready.month && wide) {
        val opened = allocateViewModel(ready.month)
        LaunchedEffect(opened) {
            opened.pin(null)
            allocate = null
        }
    } else if (ready != null && allocate == ready.month) {
        AllocateDialog(
            budget = ready,
            allocateViewModel = allocateViewModel,
            initialFocus = initialAllocateFocus,
            snackbar = snackbar,
            onClose = { allocate = null },
            onNewCategory = onNewCategory,
            onEditGroup = ::openEdit,
        )
    }

    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        when (val current = state) {
            BudgetUiState.Loading -> Column(Modifier.fillMaxSize()) {
                // The header stands where it will stand over the month: nothing jumps when the month comes.
                val month by viewModel.selectedMonth.collectAsStateWithLifecycle()
                if (tables != null) {
                    BudgetHeader(
                        month, months, null, onBack, viewModel::showPreviousMonth, viewModel::showNextMonth,
                        onPick = {}, viewModel::showMonth, {}, onNewCategory, onEditCategories,
                    )
                } else {
                    MonthHeader(month, months, onBack, viewModel::showPreviousMonth, viewModel::showNextMonth) { monthPicker = true }
                }
                MtSkeleton(SkeletonKind.Envelopes)
            }
            is BudgetUiState.NotConfigured -> NotConfiguredContent(current, currentMonth, viewModel::startBudget, onOpenCurrency)
            is BudgetUiState.Ready -> if (tables != null) {
                val toggle = { id: CategoryId ->
                    val key = id.value.toString()
                    val set = collapsedGroups.split(',').filter { it.isNotEmpty() }.toMutableSet()
                    if (!set.remove(key)) set += key
                    collapsedGroups = set.joinToString(",")
                }
                WideBudget(
                    state = current,
                    currentMonth = currentMonth,
                    tableViewModel = tables,
                    card = card,
                    selectedMonth = viewModel.selectedMonth,
                    months = months,
                    onShowMonth = viewModel::showMonth,
                    onOpenOperation = onOpenOperation,
                    onPostRecurring = onPostRecurring,
                    snackbar = snackbar,
                    collapsed = collapsedGroups.split(',').filter { it.isNotEmpty() }.toSet(),
                    onToggleGroup = toggle,
                    onBack = onBack,
                    onPrevious = viewModel::showPreviousMonth,
                    onNext = viewModel::showNextMonth,
                    onOpenUncategorized = onOpenUncategorized,
                    onNewCategory = onNewCategory,
                    onEditCategories = onEditCategories,
                    onOpenOperations = onOpenOperations,
                    initialPast = initialPast,
                    initialEditing = initialEditing,
                    initialMenu = initialMenu,
                    initialTake = initialTake,
                    timeSource = timeSource,
                )
            } else {
                MonthContent(
                    state = current,
                    listState = listState,
                    quietOpen = quietOpen,
                    onToggleQuiet = { quietOpen = !quietOpen },
                    collapsed = collapsedGroups.split(',').filter { it.isNotEmpty() }.toSet(),
                    onToggleGroup = { id ->
                        val key = id.value.toString()
                        val set = collapsedGroups.split(',').filter { it.isNotEmpty() }.toMutableSet()
                        if (!set.remove(key)) set += key
                        collapsedGroups = set.joinToString(",")
                    },
                    onOpenGroup = { show(BudgetSheet.Envelope(it)) },
                    onBack = onBack,
                    onPrevious = viewModel::showPreviousMonth,
                    onNext = viewModel::showNextMonth,
                    months = months,
                    onPickMonth = { monthPicker = true },
                    onCoverOverspent = {
                        val single = current.overspent.singleOrNull()
                        if (single != null) {
                            move = EnvelopeMover.open(current, single.categoryId, MoveIntent.Cover)
                        } else {
                            show(BudgetSheet.Overspent)
                        }
                    },
                    onOpenFree = { show(BudgetSheet.Free) },
                    onOpenExpected = { show(BudgetSheet.Expected) },
                    onOpenOverspent = {
                        val single = current.overspent.singleOrNull()
                        // The parent's own money opens the group's sheet: its id is the group's.
                        show(if (single != null) BudgetSheet.Envelope(single.categoryId) else BudgetSheet.Overspent)
                    },
                    onOpenUncategorized = onOpenUncategorized,
                    onOpenEnvelope = {
                        if (current.canEdit && current.free != null) openEdit(it) else sheet = BudgetSheet.Envelope(it)
                    },
                    onAllocate = { allocate = current.month },
                    onNewCategory = onNewCategory,
                    onEditCategories = onEditCategories,
                )
            }
        }

        val opened = edit
        val editedEnvelope = opened?.let { e -> ready?.envelopes?.firstOrNull { it.categoryId == e.categoryId } }
        val free = ready?.free?.total
        if (ready != null && opened != null && opened.month == ready.month && editedEnvelope != null && free != null) {
            val lastMonth = remember(ready, opened.categoryId) { rowsOf(ready).firstOrNull { it.categoryId == opened.categoryId }?.lastMonth } ?: LastMonth()
            MtFormSheet(
                dirty = { !saving && edit?.let { EnvelopeEditor.typed(it.text, editedEnvelope.allocated.total) } == true },
                onDismissRequest = ::closeEdit,
                wideStyle = SheetWideStyle.SidePanel,
                showDragHandle = false,
            ) {
                EnvelopeEditSheet(
                    envelope = editedEnvelope,
                    month = ready.month,
                    amountLabel = allocatedLabel(ready, opened.categoryId),
                    free = free,
                    lastMonth = lastMonth,
                    edit = opened,
                    onEdit = { change -> edit = edit?.let(change) },
                    // Over «Распределить» the card is already under this sheet.
                    onOpenBreakdown = { sheet = BudgetSheet.Envelope(opened.categoryId) }.takeIf { allocate == null },
                    // From the latest edit: keys typed in the frame of ✓ are not in this composition yet.
                    onSave = {
                        edit?.let { e -> AllocateEditor.valueToSave(e.text, CurrencyMinorUnits.of(free.currency))?.let { save(e.categoryId, Money(it, free.currency)) } }
                    },
                    childrenUncovered = ready.groups.firstOrNull { it.categoryId == opened.categoryId }?.uncoveredTotal
                        ?: Money.zero(free.currency),
                )
            }
        }

        val moving = move
        if (ready != null && moving != null && moving.month == ready.month) {
            MtFormSheet(
                dirty = { !saving && move?.let { EnvelopeMover.typed(it, ready.mainCurrency) } == true },
                onDismissRequest = ::closeMove,
                wideStyle = SheetWideStyle.SidePanel,
                showDragHandle = false,
            ) {
                EnvelopeMoveSheet(state = ready, move = moving, onMove = { change -> move = move?.let(change) }, onSave = ::saveMove, latest = { move })
            }
        }

        // Declared after the edit sheet: a breakdown opened from it lies on top, and closing it returns to the typed amount.
        val openSheet = sheet
        // Wide, a breakdown is a sheet only over the edit or the move; else it moves to the column (no frame of a dialog).
        // Over the amount a move takes the place of the card it was opened from.
        if (ready != null && openSheet != null && (edit == null || move == null) && (!wide || edit != null || move != null)) {
            MtAdaptiveSheet(onDismissRequest = { sheet = null }, showDragHandle = false) {
                sheetContent(ready, openSheet, { sheet = it }, { sheet = null }, { sheet = null })
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Spacing.space4))
    }

    if (monthPicker && !wide) {
        val selected by viewModel.selectedMonth.collectAsStateWithLifecycle()
        MonthSheet(
            months = monthChoices(months, selected),
            selected = selected,
            onSelect = {
                viewModel.showMonth(it)
                monthPicker = false
            },
            onDismiss = { monthPicker = false },
        )
    }

    // The expected incomes may be gone while their sheet is open: they arrived or were deleted.
    LaunchedEffect(ready?.expected == null, sheet, card.shown) {
        if (ready != null && ready.expected == null && sheet == BudgetSheet.Expected) sheet = null
        if (ready != null && ready.expected == null && card.shown == BudgetSheet.Expected) card.replace(null)
    }
    // Every envelope was covered while the list was open.
    LaunchedEffect(ready?.overspent?.isEmpty(), sheet, card.shown) {
        if (ready != null && ready.overspent.isEmpty() && sheet == BudgetSheet.Overspent) sheet = null
        if (ready != null && ready.overspent.isEmpty() && card.shown == BudgetSheet.Overspent) card.replace(null)
    }
    // A month restored from a previous screen of another month is not shown.
    LaunchedEffect(ready?.month, allocate, edit?.month, move?.month) {
        if (ready != null && allocate != null && allocate != ready.month) allocate = null
        if (ready != null && edit != null && edit?.month != ready.month) closeEdit()
        if (ready != null && move != null && move?.month != ready.month) closeMove()
    }
}

/** «Распределить» in a full-screen dialog: it takes system back (Esc on desktop) and keeps taps from the month. */
@Composable
private fun AllocateDialog(
    budget: BudgetUiState.Ready,
    allocateViewModel: @Composable (YearMonth) -> AllocateViewModel,
    initialFocus: CategoryId?,
    snackbar: SnackbarHostState,
    onClose: () -> Unit,
    onNewCategory: () -> Unit,
    onEditGroup: (CategoryId) -> Unit,
) {
    val viewModel = allocateViewModel(budget.month)
    // The pin is released here, not when the screen leaves the composition: a rotation recreates it with the focus.
    val close = { viewModel.pin(null); onClose() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.errors.collect { snackbar.showSnackbar("Не получилось: ${it.message.orEmpty()}") }
    }
    MtFullScreenDialog(onDismissRequest = close) {
        when (val current = state) {
            AllocateUiState.Loading -> Column(Modifier.fillMaxSize()) {
                AllocateHeader(budget.month, close)
                MtSkeleton(SkeletonKind.Envelopes)
            }
            AllocateUiState.Unavailable -> LaunchedEffect(Unit) { close() }
            is AllocateUiState.Ready -> AllocateScreen(
                state = current,
                budget = budget,
                initialFocus = viewModel.focus ?: initialFocus,
                initialKeypadShown = viewModel.keypadShown,
                onKeypadShown = viewModel::setKeypadShown,
                onSetAllocated = viewModel::setAllocated,
                onPin = viewModel::pin,
                onClose = close,
                onNewCategory = onNewCategory,
                onEditGroup = onEditGroup,
                onSetAll = viewModel::setAll,
                onBulkDone = { plan ->
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        AllocateBulk.doneText(plan),
                        actionLabel = if (plan.isEmpty) null else "Вернуть",
                        duration = SnackbarDuration.Long,
                    )
                    result == SnackbarResult.ActionPerformed
                },
                snackbarHost = { SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Spacing.space4)) },
                snackbarShown = snackbar.currentSnackbarData != null,
            )
        }
        if (state !is AllocateUiState.Ready) SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Spacing.space4))
    }
}

@Composable
private fun MonthContent(
    state: BudgetUiState.Ready,
    listState: LazyListState,
    months: ClosedRange<YearMonth>?,
    quietOpen: Boolean,
    onToggleQuiet: () -> Unit,
    collapsed: Set<String>,
    onToggleGroup: (CategoryId) -> Unit,
    onOpenGroup: (CategoryId) -> Unit,
    onBack: (() -> Unit)?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPickMonth: () -> Unit,
    onOpenFree: () -> Unit,
    onOpenExpected: () -> Unit,
    onOpenOverspent: () -> Unit,
    onCoverOverspent: () -> Unit,
    onOpenUncategorized: () -> Unit,
    onOpenEnvelope: (CategoryId) -> Unit,
    onAllocate: () -> Unit,
    onNewCategory: () -> Unit,
    onEditCategories: () -> Unit,
) {
    val main = state.mainCurrency
    val sections = remember(state.groups) { envelopeSections(state.groups) }
    val stacked = LocalDensity.current.fontScale >= 1.5f
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = Spacing.space6)) {
        item { MonthHeader(state.month, months, onBack, onPrevious, onNext, onPickMonth) }
        item {
            Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                val free = state.free
                if (free != null) {
                    ToAssign(amount = free.total, onAmountClick = onOpenFree, onAssign = onAllocate)
                    if (state.overspent.isNotEmpty()) {
                        BudgetAlertRow(
                            title = overspentTitle(state.overspent.map { minusOf(it, main) }.sum(main)),
                            subtitle = overspentSubtitle(state.overspent.size),
                            tone = BudgetAlertTone.Over,
                            onClick = onOpenOverspent,
                            action = "Покрыть",
                            onAction = onCoverOverspent,
                        )
                    }
                    state.uncategorized?.let {
                        BudgetAlertRow(title = uncategorizedTitle(it), tone = BudgetAlertTone.Todo, onClick = onOpenUncategorized)
                    }
                } else {
                    InfoPlate(beforeStartText(state.startMonth))
                }
                if (state.warnings.isNotEmpty()) WarningsPlate(state.warnings)
            }
        }
        val expected = state.expected
        if (state.free != null && expected != null) {
            item {
                ExpectedRowContent(
                    expected,
                    stacked,
                    Modifier
                        .clickable(role = Role.Button, onClick = onOpenExpected)
                        .heightIn(min = 56.dp)
                        .padding(horizontal = Spacing.space4, vertical = Spacing.space2),
                )
            }
        }
        item {
            val envelopes = state.envelopes
            MonthTotals(
                listOfNotNull(
                    "Распределено" to formatAmount(envelopes.map { it.allocated.total }.sum(main), AmountSign.Auto),
                    Words.SPENT to formatAmount(monthSpent(envelopes, main), AmountSign.Auto),
                    ("Доступно" to formatAmount(envelopes.mapNotNull { it.available?.total }.sum(main), AmountSign.Auto))
                        .takeIf { !state.isBeforeStart },
                ),
                stacked,
                Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4, bottom = Spacing.space2),
            )
        }
        mainSection(sections.main, state, collapsed, onOpenEnvelope, onOpenGroup, onToggleGroup)
        if (sections.quietCount > 0) {
            item(key = "section-quiet") {
                ListHeader(
                    title = countLabel(Words.QUIET, sections.quietCount),
                    modifier = Modifier.clickable(onClickLabel = if (quietOpen) "Свернуть" else "Развернуть", onClick = onToggleQuiet),
                    icon = if (quietOpen) "expand_less" else "expand_more",
                    stacked = stacked,
                )
            }
            if (quietOpen) quietSection(sections.quiet, state, onOpenEnvelope, onOpenGroup)
        }
        item(key = "new-category") { NewCategoryRow(onNewCategory) }
        item(key = "edit-categories") { EditCategoriesRow(onEditCategories) }
    }
}

/** A group with subcategories is the parent row and, expanded, its rows as a tree. */
private fun LazyListScope.mainSection(
    sections: List<EnvelopeSection>,
    state: BudgetUiState.Ready,
    collapsed: Set<String>,
    onOpenEnvelope: (CategoryId) -> Unit,
    onOpenGroup: (CategoryId) -> Unit,
    onToggleGroup: (CategoryId) -> Unit,
) {
    sections.forEach { section ->
        val group = section.group
        val isCollapsed = group.categoryId.value.toString() in collapsed
        if (group.hasSubcategories) {
            item(key = "group-${group.categoryId.value}") {
                EnvelopeRow(
                    row = groupData(group, groupCaption(group, state.month), isCollapsed),
                    onClick = { onOpenGroup(group.categoryId) },
                    expanded = (!isCollapsed).takeIf { section.envelopes.isNotEmpty() },
                    onToggle = { onToggleGroup(group.categoryId) },
                )
            }
            if (isCollapsed) return@forEach
        }
        itemsIndexed(section.envelopes, key = { _, it -> "env-${it.categoryId.value}" }) { index, envelope ->
            EnvelopeRow(
                row = envelopeData(envelope, envelopeCaption(envelope, state.month)),
                onClick = { onOpenEnvelope(envelope.categoryId) },
                chevron = !state.canEdit,
                tree = when {
                    !group.hasSubcategories -> null
                    index == section.envelopes.lastIndex -> TreeLine.Last
                    else -> TreeLine.Middle
                },
            )
        }
    }
}

/** «Без движения»: flat rows, a subcategory says its group; a group without subcategories to show is a row itself. */
private fun LazyListScope.quietSection(
    sections: List<EnvelopeSection>,
    state: BudgetUiState.Ready,
    onOpenEnvelope: (CategoryId) -> Unit,
    onOpenGroup: (CategoryId) -> Unit,
) {
    sections.forEach { section ->
        val group = section.group
        if (section.envelopes.isEmpty()) {
            item(key = "group-quiet-${group.categoryId.value}") {
                EnvelopeRow(
                    row = groupData(group, groupCaption(group, state.month), collapsed = true),
                    onClick = { onOpenGroup(group.categoryId) },
                )
            }
        }
        items(section.envelopes, key = { "env-${it.categoryId.value}" }) { envelope ->
            EnvelopeRow(
                row = envelopeData(envelope, if (group.hasSubcategories) group.name else envelopeCaption(envelope, state.month)),
                onClick = { onOpenEnvelope(envelope.categoryId) },
                chevron = !state.canEdit,
            )
        }
    }
}

/** Last line of the envelope lists: opens the new category form. */
@Composable
internal fun NewCategoryRow(onClick: () -> Unit) = LinkRow("add", "Новая категория", onClick)

/** Under «Новая категория» on the month: the categories screen, to rename, regroup or archive envelopes. */
@Composable
private fun EditCategoriesRow(onClick: () -> Unit) = LinkRow("edit", "Изменить категории", onClick)

/** A link among the rows: the sign in the place of an avatar. */
@Composable
private fun LinkRow(icon: String, text: String, onClick: () -> Unit) {
    val primary = MonetaTheme.colors.primary
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = Spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { MtIcon(icon, size = 20.dp, tint = primary) }
        Text(text, style = MonetaTheme.roles.row, color = primary)
    }
}

/** «Бюджет» and the months; with a large text the months stand under the title across the whole width. */
@Composable
private fun MonthHeader(
    month: YearMonth,
    months: ClosedRange<YearMonth>?,
    onBack: (() -> Unit)?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPick: () -> Unit,
) {
    val large = LocalDensity.current.fontScale >= 1.5f
    val switch = @Composable { modifier: Modifier -> MonthSwitch(month, months, large, onPrevious, onNext, onPick, modifier) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = if (onBack != null) Spacing.space1 else Spacing.space4, end = Spacing.space2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    MtIcon("arrow_back", tint = MonetaTheme.colors.onSurface, contentDescription = "Назад")
                }
            }
            Text("Бюджет", style = MonetaTheme.typography.headlineSmall, color = MonetaTheme.colors.onSurface, softWrap = false, maxLines = 1)
            if (!large) Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { switch(Modifier) }
        }
        if (large) switch(Modifier.fillMaxWidth().padding(start = Spacing.space2, end = Spacing.space2, bottom = Spacing.space2))
    }
}

@Composable
private fun MonthSwitch(
    month: YearMonth,
    months: ClosedRange<YearMonth>?,
    large: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MonetaTheme.colors
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (large) Arrangement.SpaceBetween else Arrangement.spacedBy(Spacing.space1),
    ) {
        MonthArrow("chevron_left", "Предыдущий месяц", large, months == null || month > months.start, onPrevious)
        Box(
            Modifier
                .heightIn(min = if (large) 48.dp else 32.dp)
                .clip(MtShapes.sm)
                .background(colors.secondaryContainer)
                .clickable(role = Role.Button, onClickLabel = "Выбрать месяц", onClick = onPick)
                .padding(horizontal = Spacing.space3),
            contentAlignment = Alignment.Center,
        ) {
            Text(RuDates.title(month), style = MonetaTheme.roles.label, color = colors.onSecondaryContainer, softWrap = false, maxLines = 1)
        }
        MonthArrow("chevron_right", "Следующий месяц", large, months == null || month < months.endInclusive, onNext)
    }
}

@Composable
private fun MonthArrow(icon: String, description: String, large: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val tint = MonetaTheme.colors.onSurfaceVariant
    IconButton(onClick = onClick, modifier = if (large) Modifier.size(48.dp) else Modifier, enabled = enabled) {
        MtIcon(icon, size = if (large) 36.dp else 24.dp, tint = if (enabled) tint else tint.copy(alpha = DISABLED_ARROW), contentDescription = description)
    }
}

private const val DISABLED_ARROW = 0.38f

/** The months to choose from, opened on the [selected] one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MonthSheet(months: List<YearMonth>, selected: YearMonth, onSelect: (YearMonth) -> Unit, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    val list = rememberLazyListState(maxOf(0, months.indexOf(selected)))
    MtAdaptiveSheet(onDismissRequest = onDismiss) {
        Text(
            "Месяц",
            style = MonetaTheme.roles.nav,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = Spacing.space6, vertical = Spacing.space2),
        )
        LazyColumn(state = list) {
            items(months, key = { it.toString() }) { month ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = month == selected, role = Role.RadioButton) { onSelect(month) }
                        .heightIn(min = 56.dp)
                        .padding(start = Spacing.space4, end = Spacing.space6),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(RuDates.title(month), style = MonetaTheme.roles.row, color = colors.onSurface, modifier = Modifier.weight(1f))
                    if (month == selected) MtIcon("check", tint = colors.primary)
                }
            }
        }
    }
}

/** A currency the budget cannot count: its amounts are left out. */
@Composable
internal fun WarningsPlate(warnings: List<BudgetWarning>) {
    BudgetAlertRow(
        title = noRateTitle(warnings),
        tone = BudgetAlertTone.Todo,
        onClick = null,
        subtitle = noRateNote(warnings),
        icon = MtIcons.WARNING,
    )
}

@Composable
private fun NotConfiguredContent(
    state: BudgetUiState.NotConfigured,
    currentMonth: YearMonth,
    onStart: (YearMonth) -> Unit,
    onOpenCurrency: () -> Unit,
) {
    MtEmpty(
        "donut_large",
        if (state.missingMainCurrency) NO_MAIN_CURRENCY_TITLE else NOT_STARTED_TITLE,
        Modifier.fillMaxSize(),
    ) {
        if (state.missingMainCurrency) {
            MtButton(CHOOSE_CURRENCY, onClick = onOpenCurrency)
        } else {
            MtButton(startText(currentMonth), onClick = { onStart(currentMonth) })
        }
    }
}

/** Overspending of the previous month taken from this month's free money, by envelope. */
internal fun overspendingOf(state: BudgetUiState.Ready, categoryId: CategoryId): BreakdownLine.OverspendingLine? =
    state.free?.lines?.filterIsInstance<BreakdownLine.OverspendingLine>()
        ?.firstOrNull { it.categoryId == categoryId && it.month == state.month.minusMonth() }
