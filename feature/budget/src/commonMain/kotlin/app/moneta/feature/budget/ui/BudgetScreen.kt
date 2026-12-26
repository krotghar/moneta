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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetWarning
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtCardCloseButton
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.component.MtListDetailPlaceholder
import app.moneta.core.designsystem.component.SheetWideStyle
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.EnvelopeGroupHeader
import app.moneta.core.designsystem.component.EnvelopeNote
import app.moneta.core.designsystem.component.EnvelopeNoteKind
import app.moneta.core.designsystem.component.EnvelopeRow
import app.moneta.core.designsystem.component.BudgetAlertRow
import app.moneta.core.designsystem.component.BudgetAlertTone
import app.moneta.core.designsystem.component.TreeLine
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtFullScreenDialog
import app.moneta.core.designsystem.component.ToAssign
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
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
import app.moneta.feature.budget.state.EnvelopeMover
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeSection
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.envelopeSections
import app.moneta.feature.budget.state.ExpectedIncomeUi
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.wide.WideBudget
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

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
    initialQuietOpen: Boolean = false,
    initialCollapsed: Set<CategoryId> = emptySet(),
    /** Wide window only: the past months shown, a cell opened with the text typed. */
    initialPast: Boolean = false,
    initialEditing: Pair<CategoryId, String>? = null,
    /** Wide window only: the menu of a row opened, «Взять из другого конверта» of a card expanded. */
    initialMenu: CategoryId? = null,
    initialTake: CategoryId? = null,
    onBack: (() -> Unit)? = null,
    onOpenOperation: (OperationId) -> Unit = {},
    onPostRecurring: (RecurringOperationId, LocalDate) -> Unit = { _, _ -> },
    onNewCategory: () -> Unit = {},
    onOpenUncategorized: () -> Unit = {},
    onEditCategories: () -> Unit = {},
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
    val treeNoticeShown by viewModel.treeNoticeShown.collectAsStateWithLifecycle()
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
        if (saving) return
        saving = true
        viewModel.move((from as? MoveEnd.Envelope)?.categoryId, (to as? MoveEnd.Envelope)?.categoryId, amount, ::closeMove)
    }
    fun save(categoryId: CategoryId, amount: Money) {
        if (saving) return
        saving = true
        viewModel.setAllocated(categoryId, amount, ::closeEdit)
    }

    val listState = rememberLazyListState()
    val ready = state as? BudgetUiState.Ready
    // The month table writes through its own model, with «Вернуть»; the phone does not have one.
    val tables = if (wide) tableViewModel() else null
    // Opens the amount edit of the envelope; [amount] — what the field starts from, the allocated amount by default.
    fun openEdit(categoryId: CategoryId, amount: Money? = null) {
        val month = ready?.month ?: return
        // No envelope (an archived parent of a group): its breakdown says so.
        val envelope = ready.envelopes.firstOrNull { it.categoryId == categoryId } ?: run {
            show(BudgetSheet.Envelope(categoryId))
            return
        }
        val start = amount ?: envelope.allocated.total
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
            BudgetSheet.Free -> FreeSheet(budget)
            BudgetSheet.Expected -> ExpectedSheet(budget, onOpenOperation, onPostRecurring)
            BudgetSheet.Overspent -> OverspentSheet(
                budget,
                onOpen = { open(BudgetSheet.Envelope(it)) },
                onCoverAll = {
                    close()
                    if (tables != null) tables.coverAll(budget.month) else allocate = budget.month
                },
            )
            is BudgetSheet.Envelope -> EnvelopeSheet(
                state = budget,
                categoryId = openSheet.categoryId,
                onPostRecurring = onPostRecurring,
                onOpen = { open(BudgetSheet.Envelope(it)) },
                // The release works on the current month, so past months do not offer it.
                onRelease = if (budget.month >= maxOf(currentMonth, budget.startMonth)) {
                    { viewModel.releaseToFree(openSheet.categoryId) { close(); closeEdit() } }
                } else {
                    null
                },
                onEdit = { amount ->
                    leave()
                    // Back to an edit already open for this envelope keeps what was typed there.
                    if (amount != null || edit?.categoryId != openSheet.categoryId) openEdit(openSheet.categoryId, amount)
                },
                onMove = { cover ->
                    leave()
                    closeEdit()
                    move = EnvelopeMover.open(budget, openSheet.categoryId, cover)
                },
            )
        }
    }
    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        when (val current = state) {
            BudgetUiState.Loading -> Unit
            is BudgetUiState.NotConfigured -> NotConfiguredContent(current, currentMonth, viewModel::startBudget)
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
                    onOpenOperation = onOpenOperation,
                    onPostRecurring = onPostRecurring,
                    snackbar = snackbar,
                    collapsed = collapsedGroups.split(',').filter { it.isNotEmpty() }.toSet(),
                    onToggleGroup = toggle,
                    treeNoticeShown = treeNoticeShown,
                    onDismissTreeNotice = viewModel::dismissTreeNotice,
                    onBack = onBack,
                    onPrevious = viewModel::showPreviousMonth,
                    onNext = viewModel::showNextMonth,
                    onOpenUncategorized = onOpenUncategorized,
                    onNewCategory = onNewCategory,
                    onEditCategories = onEditCategories,
                    initialPast = initialPast,
                    initialEditing = initialEditing,
                    initialMenu = initialMenu,
                    initialTake = initialTake,
                )
            } else MtCardLayout(
                state = card,
                main = {
                    MonthContent(
                        state = current,
                        selection = (card.shown as? BudgetSheet.Envelope)?.categoryId.takeIf { wide },
                        wide = wide,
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
                        treeNoticeShown = treeNoticeShown,
                        onDismissTreeNotice = viewModel::dismissTreeNotice,
                        onBack = onBack,
                        onPrevious = viewModel::showPreviousMonth,
                        onNext = viewModel::showNextMonth,
                        onOpenFree = { show(BudgetSheet.Free) },
                        onOpenExpected = { show(BudgetSheet.Expected) },
                        onOpenOverspent = {
                            val single = current.overspent.singleOrNull()
                            // The parent's own money opens the group's sheet: its id is the group's.
                            show(if (single != null) BudgetSheet.Envelope(single.categoryId) else BudgetSheet.Overspent)
                        },
                        onOpenUncategorized = onOpenUncategorized,
                        onOpenEnvelope = {
                            when {
                                wide -> card.show(BudgetSheet.Envelope(it))
                                current.canEdit && current.free != null -> openEdit(it)
                                else -> sheet = BudgetSheet.Envelope(it)
                            }
                        },
                        onAllocate = { allocate = current.month },
                        onNewCategory = onNewCategory,
                        onEditCategories = onEditCategories,
                    )
                },
                card = { item ->
                    DetailPane { sheetContent(current, item, { card.show(it) }, { card.replace(null) }, {}) }
                },
                // Nothing chosen beside the table — the breakdown of «Свободно»; before the start there is none. Over the
                // table (the narrowest wide window) nothing opens by itself.
                empty = {
                    if (current.free != null) {
                        DetailPane { sheetContent(current, BudgetSheet.Free, { card.show(it) }, {}, {}) }
                    } else {
                        MtListDetailPlaceholder("Выберите конверт")
                    }
                },
                minCardWidth = 360.dp,
            )
        }

        val opened = edit
        val editedEnvelope = opened?.let { e -> ready?.envelopes?.firstOrNull { it.categoryId == e.categoryId } }
        val free = ready?.free?.total
        if (ready != null && opened != null && opened.month == ready.month && editedEnvelope != null && free != null) {
            val lastMonthSpent by viewModel.lastMonthSpent.collectAsStateWithLifecycle()
            MtAdaptiveSheet(onDismissRequest = ::closeEdit, wideStyle = SheetWideStyle.SidePanel, showDragHandle = false) {
                EnvelopeEditSheet(
                    envelope = editedEnvelope,
                    month = ready.month,
                    free = free,
                    lastMonthSpent = lastMonthSpent[opened.categoryId],
                    edit = opened,
                    onEdit = { change -> edit = edit?.let(change) },
                    onOpenBreakdown = { sheet = BudgetSheet.Envelope(opened.categoryId) },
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
            MtAdaptiveSheet(onDismissRequest = ::closeMove, wideStyle = SheetWideStyle.SidePanel, showDragHandle = false) {
                EnvelopeMoveSheet(state = ready, move = moving, onMove = { change -> move = move?.let(change) }, onSave = ::saveMove, latest = { move })
            }
        }

        // Declared after the edit sheet: a breakdown opened from it lies on top, and closing it returns to the typed amount.
        val openSheet = sheet
        // Wide, a breakdown is a sheet only over the edit or the move; else it moves to the column (no frame of a dialog).
        if (ready != null && openSheet != null && (!wide || edit != null || move != null)) {
            MtAdaptiveSheet(onDismissRequest = { sheet = null }, showDragHandle = false) {
                sheetContent(ready, openSheet, { sheet = it }, { sheet = null }, { sheet = null })
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Spacing.space4))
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
        )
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
            AllocateUiState.Loading -> Unit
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
    /** The envelope or group shown in the detail column; with [wide] off rows are not selectable. */
    selection: CategoryId?,
    wide: Boolean,
    listState: LazyListState,
    quietOpen: Boolean,
    onToggleQuiet: () -> Unit,
    collapsed: Set<String>,
    onToggleGroup: (CategoryId) -> Unit,
    onOpenGroup: (CategoryId) -> Unit,
    treeNoticeShown: Boolean,
    onDismissTreeNotice: () -> Unit,
    onBack: (() -> Unit)?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenFree: () -> Unit,
    onOpenExpected: () -> Unit,
    onOpenOverspent: () -> Unit,
    onOpenUncategorized: () -> Unit,
    onOpenEnvelope: (CategoryId) -> Unit,
    onAllocate: () -> Unit,
    onNewCategory: () -> Unit,
    onEditCategories: () -> Unit,
) {
    val main = state.mainCurrency
    val envelopes = state.envelopes
    val sections = remember(state.groups) { envelopeSections(state.groups) }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = Spacing.space6)) {
        item { MonthHeader(state.month, onBack, onPrevious, onNext) }
        item {
            Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space3)) {
                val free = state.free
                if (free != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
                        ToAssign(
                            amount = free.total,
                            caption = "на бюджетных счетах",
                            onAmountClick = onOpenFree,
                            onAssign = onAllocate,
                            negativeHint = "Не хватает ${formatAmount(-free.total, AmountSign.None)}. " +
                                "Уменьшите суммы в конвертах — разница вернётся в Свободные.",
                        )
                        if (state.overspent.isNotEmpty()) {
                            BudgetAlertRow(
                                title = overspentTitle(state.overspent, main),
                                subtitle = overspentSubtitle(state.overspent),
                                tone = BudgetAlertTone.Over,
                                onClick = onOpenOverspent,
                                modifier = Modifier.padding(top = Spacing.space1),
                            )
                        }
                        state.uncategorized?.let {
                            BudgetAlertRow(
                                title = uncategorizedTitle(it),
                                subtitle = UNCATEGORIZED_HINT,
                                tone = BudgetAlertTone.Todo,
                                onClick = onOpenUncategorized,
                                modifier = Modifier.padding(top = Spacing.space1),
                            )
                        }
                        state.expected?.let { ExpectedRow(it, onOpenExpected) }
                    }
                    if (treeNoticeShown) {
                        InfoPlate(
                            TREE_NOTICE,
                            inset = 0.dp,
                            actionLabel = "Понятно",
                            onAction = onDismissTreeNotice,
                        )
                    }
                } else {
                    InfoPlate(beforeStartText(state.startMonth), inset = 0.dp)
                }
                if (state.warnings.isNotEmpty()) WarningsPlate(state.warnings)
            }
        }
        item { Totals(envelopes, main, state.isBeforeStart) }
        envelopeSection(sections.main, "main", state, onOpenEnvelope, onOpenGroup, onToggleGroup, collapsed, tree = true, selection, wide)
        if (sections.quietCount > 0) {
            item(key = "section-quiet") { SectionToggle("$QUIET_SECTION_TITLE · ${sections.quietCount}", quietOpen, onToggleQuiet) }
            if (quietOpen) envelopeSection(sections.quiet, "quiet", state, onOpenEnvelope, onOpenGroup, onToggleGroup, collapsed, tree = false, selection, wide)
        }
        item(key = "new-category") { NewCategoryRow(onNewCategory) }
        item(key = "edit-categories") { EditCategoriesRow(onEditCategories) }
    }
}

private const val QUIET_SECTION_TITLE = "Без движения"

internal const val TREE_NOTICE = "Перерасход подкатегорий теперь покрывается из денег родительской категории — «Свободно» могло измениться"

internal fun beforeStartText(start: YearMonth): String =
    "Бюджет ведётся с ${RuDates.genitive(start)} ${start.year}. Здесь — справочно, что было запланировано и потрачено до старта."

/**
 * Groups of one list section. In the main list a group with subcategories is the parent row (the sum of its own money and
 * the subcategories, with the expand button unless no subcategory is listed) and, expanded, its rows as a tree; in «Без движения» ([tree] is off) it is a
 * plain title. [keyPrefix] keeps keys unique across sections.
 */
private fun LazyListScope.envelopeSection(
    sections: List<EnvelopeSection>,
    keyPrefix: String,
    state: BudgetUiState.Ready,
    onOpenEnvelope: (CategoryId) -> Unit,
    onOpenGroup: (CategoryId) -> Unit,
    onToggleGroup: (CategoryId) -> Unit,
    collapsed: Set<String>,
    tree: Boolean,
    selection: CategoryId?,
    wide: Boolean,
) {
    // Wide: the row shown in the detail column is highlighted and read out as selected; narrow: no selection at all.
    fun selected(id: CategoryId): Boolean? = if (wide) id == selection else null
    sections.forEach { section ->
        val group = section.group
        val isCollapsed = group.categoryId.value.toString() in collapsed
        if (group.hasSubcategories && !tree) item(key = "group-$keyPrefix-${group.categoryId.value}") {
            EnvelopeGroupHeader(
                modifier = Modifier.rowSelection(selected(group.categoryId)).clickable { onOpenGroup(group.categoryId) },
                name = group.name,
                trailing = "",
                icon = "chevron_right",
            )
        }
        if (group.hasSubcategories && tree) item(key = "group-$keyPrefix-${group.categoryId.value}") {
            val available = group.available ?: (group.allocated - group.spent)
            BoxWithConstraints {
                val caption = fittingCaption(groupCaptionVariants(group), available, maxWidth, chevron = true)
                EnvelopeRow(
                    name = group.name,
                    icon = group.visual.icon,
                    color = group.visual.color,
                    caption = caption,
                    available = available,
                    onClick = { onOpenGroup(group.categoryId) },
                    modifier = Modifier.rowSelection(selected(group.categoryId)),
                    note = groupNote(group, collapsed = isCollapsed),
                    nameTrailing = if (section.envelopes.isEmpty()) null else {
                        {
                            Box(
                                Modifier.size(40.dp).clip(MtShapes.full).clickable(role = Role.Button) { onToggleGroup(group.categoryId) },
                                contentAlignment = Alignment.Center,
                            ) {
                                MtIcon(
                                    if (isCollapsed) "expand_more" else "expand_less",
                                    size = 20.dp,
                                    contentDescription = if (isCollapsed) "Показать подкатегории" else "Свернуть подкатегории",
                                    tint = MonetaTheme.colors.onSurfaceVariant,
                                )
                            }
                        }
                    },
                )
            }
        }
        if (group.hasSubcategories && tree && isCollapsed) return@forEach
        itemsIndexed(section.envelopes, key = { _, it -> "env-${it.categoryId.value}" }) { index, envelope ->
            val available = envelope.available?.total ?: (envelope.allocated.total + envelope.activity.total)
            val treeLine = if (group.hasSubcategories && tree) {
                if (index == section.envelopes.lastIndex) TreeLine.Last else TreeLine.Middle
            } else {
                null
            }
            BoxWithConstraints {
                val caption = fittingCaption(
                    envelopeCaptionVariants(envelope), available, maxWidth, chevron = !state.canEdit || wide,
                    indent = if (treeLine != null) 42.dp else 0.dp,
                )
                EnvelopeRow(
                    name = envelope.name,
                    icon = envelope.visual.icon,
                    color = envelope.visual.color,
                    caption = caption,
                    available = available,
                    onClick = { onOpenEnvelope(envelope.categoryId) },
                    modifier = Modifier.rowSelection(selected(envelope.categoryId)),
                    note = envelopeNote(envelope),
                    chevron = !state.canEdit || wide,
                    treeChild = treeLine,
                )
            }
        }
    }
}

/** Background and state of a row that can be shown in the detail column; `null` — a narrow window, nothing changes. */
@Composable
private fun Modifier.rowSelection(selected: Boolean?): Modifier = when (selected) {
    null -> this
    true -> background(MonetaTheme.colors.secondaryContainer).semantics { this.selected = true }
    false -> semantics { this.selected = false }
}

/** The card of a wide window: a breakdown sheet's content in a column of a readable width. */
@Composable
private fun DetailPane(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MonetaTheme.colors.surfaceContainerLow),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The sheets have no header to put it in; it is there only when the card covers the table.
        MtCardCloseButton(Modifier.align(Alignment.End).padding(top = Spacing.space2, end = Spacing.space2))
        Box(Modifier.weight(1f).widthIn(max = DETAIL_MAX_WIDTH)) { content() }
    }
}

private val DETAIL_MAX_WIDTH = 640.dp

/** Header of a collapsed list section, as the archive line of the categories screen. */
@Composable
private fun SectionToggle(title: String, open: Boolean, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MonetaTheme.typography.titleSmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        MtIcon(if (open) "expand_less" else "expand_more", tint = colors.onSurfaceVariant)
    }
}

/** Last line of the envelope lists: opens the new category form. */
@Composable
internal fun NewCategoryRow(onClick: () -> Unit) {
    val primary = MonetaTheme.colors.primary
    Row(
        Modifier.fillMaxWidth().height(56.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("add", tint = primary)
        Text("Новая категория", style = MonetaTheme.typography.labelLarge, color = primary)
    }
}

/** Under «Новая категория» on the month: the categories screen, to rename, regroup or archive envelopes. */
@Composable
private fun EditCategoriesRow(onClick: () -> Unit) {
    val primary = MonetaTheme.colors.primary
    Row(
        Modifier.fillMaxWidth().height(48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.space4),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon("edit", tint = primary)
        Text("Изменить категории", style = MonetaTheme.typography.labelLarge, color = primary, modifier = Modifier.weight(1f))
        MtIcon("chevron_right", tint = primary)
    }
}

/** Reference line under «Свободные»: what is expected up to the end of the month; opens the list of incomes. */
@Composable
private fun ExpectedRow(expected: ExpectedIncomeUi, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val planned = MonetaTheme.extendedColors.planned
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MtShapes.xs)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space1, vertical = Spacing.space2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            MtIcon(MtIcons.PLANNED, size = 18.dp, tint = planned)
        }
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    append("Ожидается до конца месяца: ")
                    withStyle(SpanStyle(color = planned, fontWeight = FontWeight.Medium)) {
                        append(withCurrencyGlyphs(formatAmount(expected.total, AmountSign.Plus)))
                    }
                },
                style = MonetaTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurface,
            )
            Text(
                withCurrencyGlyphs(expectedSubline(expected)),
                style = MonetaTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        MtIcon("chevron_right", size = 20.dp, tint = colors.onSurfaceVariant)
    }
}

/** First caption variant that fits the row's one line next to «Доступно»; the shortest one otherwise. Measured, never cut. */
@Composable
private fun fittingCaption(variants: List<String>, available: Money, rowWidth: Dp, chevron: Boolean, indent: Dp = 0.dp): String {
    val measurer = rememberTextMeasurer()
    val captionStyle = MonetaTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
    val availableStyle = MonetaTheme.amountTypography.medium.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    val density = LocalDensity.current
    val availableWidth = measurer.measure(withCurrencyGlyphs(formatAmount(available, AmountSign.Auto)), availableStyle, softWrap = false, maxLines = 1).size.width
    // row paddings 16 + 16, avatar 32 and gap 10, gap 10 before «Доступно» and, with the arrow, 20 and gap 2.
    val arrow = if (chevron) 22.dp else 0.dp
    val reserved = with(density) { (Spacing.space4 * 2 + 32.dp + 10.dp + 10.dp + arrow + indent).toPx() } + availableWidth
    val limit = with(density) { rowWidth.toPx() } - reserved
    return variants.firstOrNull { variant ->
        measurer.measure(withCurrencyGlyphs(variant), captionStyle, softWrap = false, maxLines = 1).size.width <= limit
    } ?: variants.last()
}

@Composable
private fun MonthHeader(month: YearMonth, onBack: (() -> Unit)?, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(start = if (onBack != null) Spacing.space1 else Spacing.space4, end = Spacing.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                MtIcon("arrow_back", tint = MonetaTheme.colors.onSurface, contentDescription = "Назад")
            }
        }
        Text("Бюджет", style = MonetaTheme.typography.headlineSmall, color = MonetaTheme.colors.onSurface, softWrap = false, maxLines = 1)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space1)) {
                IconButton(onClick = onPrevious) {
                    MtIcon("chevron_left", tint = MonetaTheme.colors.onSurfaceVariant, contentDescription = "Предыдущий месяц")
                }
                MonthChip(RuDates.title(month))
                IconButton(onClick = onNext) {
                    MtIcon("chevron_right", tint = MonetaTheme.colors.onSurfaceVariant, contentDescription = "Следующий месяц")
                }
            }
        }
    }
}

@Composable
internal fun MonthChip(label: String) {
    val colors = MonetaTheme.colors
    Box(
        Modifier.height(32.dp).clip(MtShapes.sm).background(colors.secondaryContainer).padding(horizontal = Spacing.space3),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MonetaTheme.typography.labelLarge, color = colors.onSecondaryContainer, softWrap = false, maxLines = 1)
    }
}

@Composable
private fun Totals(envelopes: List<EnvelopeUi>, main: app.moneta.core.model.money.CurrencyCode, beforeStart: Boolean) {
    val allocated = envelopes.map { it.allocated.total }.sum(main)
    val spent = -envelopes.flatMap { it.activity.lines }.map { it.amount }.filter { it.amountMinor < 0 }.sum(main)
    val available = envelopes.mapNotNull { it.available?.total }.sum(main)
    Column(Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space3, bottom = Spacing.space1)) {
        TotalRow("Распределено", allocated)
        TotalRow("Расход", spent)
        if (!beforeStart) TotalRow("Доступно", available)
    }
}

@Composable
private fun TotalRow(label: String, amount: Money) {
    Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(
            withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
            style = MonetaTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
            color = MonetaTheme.colors.onSurface,
            softWrap = false,
            maxLines = 1,
        )
    }
}

@Composable
internal fun WarningsPlate(warnings: List<BudgetWarning>) {
    val currencies = warnings.map { it.currency.value }.distinct().joinToString(", ")
    InfoPlate(
        "Нет курса $currencies к основной валюте — ${RuDates.plural(warnings.size, "сумма не учтена", "суммы не учтены", "сумм не учтено")} в бюджете. " +
            "Добавьте курс в разделе валют.",
        icon = MtIcons.WARNING,
        inset = 0.dp,
    )
}

internal fun envelopeNote(envelope: EnvelopeUi): EnvelopeNote? {
    val available = envelope.available?.total ?: return null
    val expected = envelope.expected?.total
    val covered = envelope.covered?.total?.takeIf { envelope.role == EnvelopeRole.Child && it.amountMinor > 0 }
    return when {
        available.amountMinor < 0 && covered != null -> EnvelopeNote(
            EnvelopeNoteKind.Overspent,
            "перерасход · покрыто родителем ${formatAmount(covered, AmountSign.None)} из ${formatAmount(covered - available, AmountSign.None)}",
        )
        available.amountMinor < 0 -> EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход")
        expected != null && envelope.expectedExceedsAvailable -> EnvelopeNote(
            EnvelopeNoteKind.Warning,
            "не хватит ${formatAmount(expected - available - (envelope.groupReserve ?: Money.zero(available.currency)), AmountSign.None)} на регулярные",
        )
        expected != null && envelope.expectedNeedsGroup -> EnvelopeNote(
            EnvelopeNoteKind.Planned,
            "ожидается ${formatAmount(expected, AmountSign.None)} — докроет родитель",
        )
        covered != null -> EnvelopeNote(
            EnvelopeNoteKind.Covered,
            "перерасход ${formatAmount(covered, AmountSign.None)} покрыт родителем",
        )
        expected != null && expected.amountMinor > 0 -> EnvelopeNote(
            EnvelopeNoteKind.Planned,
            "ожидается ${formatAmount(expected, AmountSign.None)}",
        )
        else -> null
    }
}

/**
 * Note under the parent's row. Expanded: only the parent's own minus («перерасход напрямую»), the subcategories' minuses
 * show under their own rows. Collapsed: also the uncovered overspending of subcategories, or what the parent covered.
 */
internal fun groupNote(group: EnvelopeGroupUi, collapsed: Boolean): EnvelopeNote? {
    val ownMinus = Money(maxOf(0L, -(group.own?.available?.total?.amountMinor ?: 0L)), group.allocated.currency)
    val missing = group.uncoveredTotal + ownMinus
    val direct = EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход напрямую · ${formatAmount(ownMinus, AmountSign.None)}")
    if (!collapsed) return direct.takeIf { ownMinus.amountMinor > 0 }
    return when {
        ownMinus.amountMinor > 0 && group.uncovered.isEmpty() -> direct
        ownMinus.amountMinor == 0L && group.uncovered.size == 1 -> EnvelopeNote(
            EnvelopeNoteKind.Overspent,
            "${group.uncovered.single().name} в минусе на ${formatAmount(missing, AmountSign.None)}, родителю нечем покрыть",
        )
        ownMinus.amountMinor == 0L && missing.amountMinor > 0 -> EnvelopeNote(
            EnvelopeNoteKind.Overspent,
            "перерасход подкатегорий · ${formatAmount(missing, AmountSign.None)}",
        )
        missing.amountMinor > 0 -> EnvelopeNote(
            EnvelopeNoteKind.Overspent,
            "перерасход группы · ${formatAmount(missing, AmountSign.None)}",
        )
        group.coveredTotal.amountMinor > 0 -> EnvelopeNote(
            EnvelopeNoteKind.Covered,
            "покрыл перерасход · ${formatAmount(group.coveredTotal, AmountSign.None)}",
        )
        else -> null
    }
}

@Composable
private fun NotConfiguredContent(state: BudgetUiState.NotConfigured, currentMonth: YearMonth, onStart: (YearMonth) -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(Spacing.space6),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MtIcon("donut_large", size = 40.dp, tint = MonetaTheme.colors.onSurfaceVariant)
        Text("Бюджет ещё не начат", style = MonetaTheme.typography.titleLarge, color = MonetaTheme.colors.onSurface)
        if (state.missingMainCurrency) {
            Text(
                "Сначала выберите основную валюту в разделе валют: в ней считаются конверты.",
                style = MonetaTheme.typography.bodyMedium,
                color = MonetaTheme.colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        } else {
            Text(
                "«Свободные» на старте — остатки бюджетных счетов. Прошлые месяцы останутся справочно.",
                style = MonetaTheme.typography.bodyMedium,
                color = MonetaTheme.colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            MtButton(
                "Начать с ${RuDates.genitive(currentMonth)} ${currentMonth.year}",
                onClick = { onStart(currentMonth) },
                icon = "play_arrow",
            )
        }
    }
}

/** Overspending of the previous month taken from this month's free money, by envelope. */
internal fun overspendingOf(state: BudgetUiState.Ready, categoryId: CategoryId): BreakdownLine.OverspendingLine? =
    state.free?.lines?.filterIsInstance<BreakdownLine.OverspendingLine>()
        ?.firstOrNull { it.categoryId == categoryId && it.month == state.month.minusMonth() }
