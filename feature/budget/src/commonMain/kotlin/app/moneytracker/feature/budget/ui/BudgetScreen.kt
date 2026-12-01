package app.moneytracker.feature.budget.ui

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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneytracker.core.budget.BreakdownLine
import app.moneytracker.core.budget.BudgetWarning
import app.moneytracker.core.designsystem.component.EnvelopeGroupHeader
import app.moneytracker.core.designsystem.component.EnvelopeNote
import app.moneytracker.core.designsystem.component.EnvelopeNoteKind
import app.moneytracker.core.designsystem.component.EnvelopeRow
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.ToAssign
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.icon.MtIcons
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.money.sum
import app.moneytracker.feature.budget.state.AllocateUiState
import app.moneytracker.feature.budget.state.AllocateViewModel
import app.moneytracker.feature.budget.state.BudgetUiState
import app.moneytracker.feature.budget.state.BudgetViewModel
import app.moneytracker.feature.budget.state.EnvelopeUi
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth

/** Where money is moved from or to. */
internal sealed interface Endpoint {
    data object Free : Endpoint
    data class Envelope(val categoryId: CategoryId) : Endpoint
}

/** Opens «Деньги в конверт»; a null side is chosen on that screen. */
internal data class MoveRequest(val from: Endpoint?, val to: Endpoint?, val amountMinor: Long? = null)

/** Breakdown sheet opened over the month. */
internal sealed interface BudgetSheet {
    data object Free : BudgetSheet
    data class Envelope(val categoryId: CategoryId) : BudgetSheet
}

/** Budget of a month with the breakdown sheets and «Деньги в конверт» on top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BudgetScreen(
    viewModel: BudgetViewModel,
    currentMonth: YearMonth,
    allocateViewModel: @Composable (YearMonth) -> AllocateViewModel,
    initialSheet: BudgetSheet? = null,
    initialMove: MoveRequest? = null,
    initialAllocate: YearMonth? = null,
    initialAllocateFocus: CategoryId? = null,
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var sheet by rememberSaveable(saver = BudgetSheetStateSaver) { mutableStateOf(initialSheet) }
    var move by rememberSaveable(saver = MoveRequestStateSaver) { mutableStateOf(initialMove) }
    var allocate by rememberSaveable(saver = AllocateMonthStateSaver) { mutableStateOf(initialAllocate) }
    // Set while an action is being saved, so a second ✓ cannot move the money twice.
    var saving by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.errors.collect {
            saving = false
            snackbar.showSnackbar("Не получилось: ${it.message.orEmpty()}")
        }
    }
    fun closeMove() {
        move = null
        saving = false
    }
    fun save(action: (onDone: () -> Unit) -> Unit) {
        if (saving) return
        saving = true
        action(::closeMove)
    }

    val listState = rememberLazyListState()
    val ready = state as? BudgetUiState.Ready
    val request = move
    Box(Modifier.fillMaxSize().background(MoneyTrackerTheme.colors.surface)) {
        when (val current = state) {
            BudgetUiState.Loading -> Unit
            is BudgetUiState.NotConfigured -> NotConfiguredContent(current, currentMonth, viewModel::startBudget)
            is BudgetUiState.Ready -> MonthContent(
                state = current,
                listState = listState,
                onBack = onBack,
                onPrevious = viewModel::showPreviousMonth,
                onNext = viewModel::showNextMonth,
                onOpenFree = { sheet = BudgetSheet.Free },
                onOpenEnvelope = { sheet = BudgetSheet.Envelope(it) },
                onMove = { move = it },
                onAllocate = { allocate = current.month },
            )
        }

        val openSheet = sheet
        if (ready != null && openSheet != null && request == null) {
            ModalBottomSheet(
                onDismissRequest = { sheet = null },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = MoneyTrackerTheme.colors.surfaceContainerLow,
                scrimColor = MoneyTrackerTheme.colors.scrim,
                shape = MtShapes.sheet,
                dragHandle = null,
            ) {
                when (openSheet) {
                    BudgetSheet.Free -> FreeSheet(ready)
                    is BudgetSheet.Envelope -> EnvelopeSheet(
                        state = ready,
                        categoryId = openSheet.categoryId,
                        onMove = {
                            sheet = null
                            move = it
                        },
                    )
                }
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Spacing.space4))
    }

    // A month restored from a previous screen of another month is not shown.
    LaunchedEffect(ready?.month, allocate) {
        if (ready != null && allocate != null && allocate != ready.month) allocate = null
    }
    // Declared before «Деньги в конверт», so that one opens on top of «Распределить» and returns to it.
    if (ready != null && allocate == ready.month) {
        AllocateDialog(
            budget = ready,
            allocateViewModel = allocateViewModel,
            initialFocus = initialAllocateFocus,
            snackbar = snackbar,
            onMove = { move = it },
            onClose = { allocate = null },
        )
    }

    // A full-screen dialog: it takes system back (Esc on desktop) and keeps taps from reaching the month.
    if (ready != null && request != null) {
        Dialog(onDismissRequest = ::closeMove, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize()) {
                MoveMoneyScreen(
                    state = ready,
                    request = request,
                    saving = saving,
                    onClose = ::closeMove,
                    onAssign = { categoryId, amount -> save { done -> viewModel.assign(categoryId, amount, done) } },
                    onMove = { from, to, amount -> save { done -> viewModel.move(from, to, amount, done) } },
                    onReturn = { categoryId, amount -> save { done -> viewModel.returnToFree(categoryId, amount, done) } },
                )
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Spacing.space4))
            }
        }
    }
}

/** «Распределить» in a full-screen dialog: it takes system back (Esc on desktop) like «Деньги в конверт». */
@Composable
private fun AllocateDialog(
    budget: BudgetUiState.Ready,
    allocateViewModel: @Composable (YearMonth) -> AllocateViewModel,
    initialFocus: CategoryId?,
    snackbar: SnackbarHostState,
    onMove: (MoveRequest) -> Unit,
    onClose: () -> Unit,
) {
    val viewModel = allocateViewModel(budget.month)
    // The pin is released here, not when the screen leaves the composition: a rotation recreates it with the focus.
    val close = { viewModel.pin(null); onClose() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.errors.collect { snackbar.showSnackbar("Не получилось: ${it.message.orEmpty()}") }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(MoneyTrackerTheme.colors.surface)) {
            when (val current = state) {
                AllocateUiState.Loading -> Unit
                AllocateUiState.Unavailable -> LaunchedEffect(Unit) { close() }
                is AllocateUiState.Ready -> AllocateScreen(
                    state = current,
                    budget = budget,
                    initialFocus = initialFocus,
                    onSetAllocated = viewModel::setAllocated,
                    onPin = viewModel::pin,
                    onMove = onMove,
                    onClose = close,
                )
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(Spacing.space4))
        }
    }
}

@Composable
private fun MonthContent(
    state: BudgetUiState.Ready,
    listState: LazyListState,
    onBack: (() -> Unit)?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenFree: () -> Unit,
    onOpenEnvelope: (CategoryId) -> Unit,
    onMove: (MoveRequest) -> Unit,
    onAllocate: () -> Unit,
) {
    val main = state.mainCurrency
    val envelopes = state.envelopes
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = Spacing.space6)) {
        item { MonthHeader(state.month, onBack, onPrevious, onNext) }
        item {
            Column(Modifier.padding(horizontal = Spacing.space4), verticalArrangement = Arrangement.spacedBy(Spacing.space3)) {
                val free = state.free
                if (free != null) {
                    ToAssign(
                        amount = free.total,
                        caption = "на бюджетных счетах",
                        onAmountClick = onOpenFree,
                        onAssign = onAllocate,
                        negativeHint = "Заберите ${formatAmount(-free.total, AmountSign.None)} из конвертов, чтобы не тратить чужие деньги",
                    )
                } else {
                    InfoPlate(
                        "Бюджет ведётся с ${RuDates.genitive(state.startMonth)} ${state.startMonth.year}. " +
                            "Здесь — справочно, что было запланировано и потрачено до старта.",
                        inset = 0.dp,
                    )
                }
                if (state.warnings.isNotEmpty()) WarningsPlate(state.warnings)
            }
        }
        item { Totals(envelopes, main, state.isBeforeStart) }
        state.groups.forEach { group ->
            if (group.hasSubcategories) item(key = "group-${group.categoryId.value}") {
                val available = group.envelopes.mapNotNull { it.available?.total }
                // The group title opens the parent's own envelope, which is hidden from the list while empty.
                EnvelopeGroupHeader(
                    modifier = Modifier.clickable { onOpenEnvelope(group.categoryId) },
                    name = group.name,
                    trailing = if (available.isEmpty()) "" else "доступно " + formatAmount(available.sum(main), AmountSign.Auto),
                    icon = "chevron_right",
                )
            }
            items(group.envelopes, key = { "env-${it.categoryId.value}" }) { envelope ->
                val available = envelope.available?.total ?: (envelope.allocated.total + envelope.activity.total)
                BoxWithConstraints {
                    val caption = fittingCaption(envelopeCaptionVariants(envelope), available, maxWidth)
                EnvelopeRow(
                    name = envelope.name,
                    icon = categoryIcon(envelope.icon),
                    color = categoryColor(envelope.color, envelope.categoryId),
                    caption = caption,
                    available = available,
                    onClick = { onOpenEnvelope(envelope.categoryId) },
                    onAvailableClick = if (state.canEdit) {
                        { onMove(MoveRequest(from = Endpoint.Free, to = Endpoint.Envelope(envelope.categoryId))) }
                    } else {
                        null
                    },
                    note = envelopeNote(envelope),
                )
                }
            }
        }
    }
}

/** First caption variant that fits the row's one line next to «Доступно»; the shortest one otherwise. Measured, never cut. */
@Composable
private fun fittingCaption(variants: List<String>, available: Money, rowWidth: Dp): String {
    val measurer = rememberTextMeasurer()
    val captionStyle = MoneyTrackerTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
    val availableStyle = MoneyTrackerTheme.amountTypography.medium.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    val density = LocalDensity.current
    val availableWidth = measurer.measure(withCurrencyGlyphs(formatAmount(available, AmountSign.Auto)), availableStyle, softWrap = false, maxLines = 1).size.width
    // row paddings 16 + 16, avatar 32 and gap 10, gap 10 before «Доступно», its arrow 20 and gap 2.
    val reserved = with(density) { (Spacing.space4 * 2 + 32.dp + 10.dp + 10.dp + 22.dp).toPx() } + availableWidth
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
                MtIcon("arrow_back", tint = MoneyTrackerTheme.colors.onSurface, contentDescription = "Назад")
            }
        }
        Text("Бюджет", style = MoneyTrackerTheme.typography.headlineSmall, color = MoneyTrackerTheme.colors.onSurface, softWrap = false, maxLines = 1)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space1)) {
                IconButton(onClick = onPrevious) {
                    MtIcon("chevron_left", tint = MoneyTrackerTheme.colors.onSurfaceVariant, contentDescription = "Предыдущий месяц")
                }
                MonthChip(RuDates.title(month))
                IconButton(onClick = onNext) {
                    MtIcon("chevron_right", tint = MoneyTrackerTheme.colors.onSurfaceVariant, contentDescription = "Следующий месяц")
                }
            }
        }
    }
}

@Composable
internal fun MonthChip(label: String) {
    val colors = MoneyTrackerTheme.colors
    Box(
        Modifier.height(32.dp).clip(MtShapes.sm).background(colors.secondaryContainer).padding(horizontal = Spacing.space3),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MoneyTrackerTheme.typography.labelLarge, color = colors.onSecondaryContainer, softWrap = false, maxLines = 1)
    }
}

@Composable
private fun Totals(envelopes: List<EnvelopeUi>, main: app.moneytracker.core.model.money.CurrencyCode, beforeStart: Boolean) {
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
        Text(label, style = MoneyTrackerTheme.typography.bodyMedium, color = MoneyTrackerTheme.colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(
            withCurrencyGlyphs(formatAmount(amount, AmountSign.Auto)),
            style = MoneyTrackerTheme.amountTypography.small.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
            color = MoneyTrackerTheme.colors.onSurface,
            softWrap = false,
            maxLines = 1,
        )
    }
}

@Composable
private fun WarningsPlate(warnings: List<BudgetWarning>) {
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
    return when {
        available.amountMinor < 0 -> EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход")
        expected != null && envelope.expectedExceedsAvailable -> EnvelopeNote(
            EnvelopeNoteKind.Warning,
            "не хватит ${formatAmount(expected - available, AmountSign.None)} на регулярные",
        )
        expected != null && expected.amountMinor > 0 -> EnvelopeNote(
            EnvelopeNoteKind.Planned,
            "ожидается ${formatAmount(expected, AmountSign.None)}",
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
        MtIcon("donut_large", size = 40.dp, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
        Text("Бюджет ещё не начат", style = MoneyTrackerTheme.typography.titleLarge, color = MoneyTrackerTheme.colors.onSurface)
        if (state.missingMainCurrency) {
            Text(
                "Сначала выберите основную валюту в разделе валют: в ней считаются конверты.",
                style = MoneyTrackerTheme.typography.bodyMedium,
                color = MoneyTrackerTheme.colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        } else {
            Text(
                "«Свободные» на старте — остатки бюджетных счетов. Прошлые месяцы останутся справочно.",
                style = MoneyTrackerTheme.typography.bodyMedium,
                color = MoneyTrackerTheme.colors.onSurfaceVariant,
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
