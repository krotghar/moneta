package app.moneta.feature.accounts.card

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.moneta.core.designsystem.component.DialogSystemBars
import app.moneta.core.designsystem.component.PlannedSheetContent
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.navigation.RecurringFormRoute
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.Amount
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.BudgetLabel
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.MtFabStack
import app.moneta.core.designsystem.component.OperationRow
import app.moneta.core.designsystem.component.PlannedOperationRow
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountId
import app.moneta.core.navigation.LoanScheduleRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.RecurringRoute
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.ReconcileRoute
import app.moneta.core.model.account.hasBankStatement
import app.moneta.feature.accounts.editor.AccountFormContent
import app.moneta.feature.accounts.logic.AccountErrors
import app.moneta.feature.accounts.logic.approxToday
import app.moneta.feature.accounts.logic.budgetFlagHint
import app.moneta.feature.accounts.logic.budgetFlagInfo
import app.moneta.feature.accounts.ui.HeaderIconButton
import app.moneta.feature.accounts.ui.InfoPlate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private const val LOAD_AHEAD_ITEMS = 20

@OptIn(ExperimentalMaterial3Api::class)
/**
 * Card of an account (`AccountEditorRoute(id)`): balance, goal, interest of a deposit or the schedule of a loan, budget
 * flag, operations history, editing.
 *
 * The FAB is a stack: «Изменить» and, above it, «⋮» with [cardFabItems]. While the list is empty there is no «⋮»; a
 * new action is one more `add(FabMenuItem(text, icon) { … })` in it. The menu closes on «back» through a
 * `NavigationBackHandler`, the snackbar sits at 96 dp, and at 144 dp when «⋮» is there.
 */
@Composable
fun AccountCardScreen(navigator: Navigator, accountId: String) {
    val id = runCatching { AccountId(Uuid.parse(accountId)) }.getOrNull()
    if (id == null) {
        NotFoundContent(navigator::navigateBack)
        return
    }
    val viewModel = koinViewModel<AccountCardViewModel>(key = accountId) { parametersOf(id) }
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) {
        viewModel.skipped.collect { key ->
            val result = snackbar.showSnackbar("Пропущено", actionLabel = "Вернуть", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) viewModel.unskip(key)
        }
    }
    var openedKey by remember { mutableStateOf<String?>(null) }
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    val hasBankStatement = (state as? AccountCardUiState.Content)?.account?.type?.hasBankStatement() == true
    val cardFabItems = buildList<FabMenuItem> {
        if (hasBankStatement) {
            add(FabMenuItem("Сверить с выпиской", "compare_arrows") { menuExpanded = false; navigator.navigateTo(ReconcileRoute(accountId)) })
        }
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = menuExpanded,
        onBackCompleted = { menuExpanded = false },
    )
    fun post(key: OccurrenceKey) = navigator.navigateTo(
        OperationEditorRoute(recurringId = key.recurringOperationId.value.toString(), occurrenceDate = key.date.toString()),
    )
    LaunchedEffect(viewModel) { viewModel.closed.collect { navigator.navigateBack() } }
    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        when (val current = state) {
            AccountCardUiState.Loading -> Unit
            AccountCardUiState.NotFound -> NotFoundContent(navigator::navigateBack)
            is AccountCardUiState.Content -> if (current.editing) {
                NavigationBackHandler(
                    state = rememberNavigationEventState(NavigationEventInfo.None),
                    isBackEnabled = true,
                    onBackCompleted = viewModel::cancelEdit,
                )
                AccountFormContent(
                    title = "Изменить счёт",
                    initial = current.form,
                    today = current.today,
                    onSave = viewModel::save,
                    onBack = viewModel::cancelEdit,
                    onArchiveToggle = if (current.account.archived) viewModel::unarchive else viewModel::archive,
                    onDelete = viewModel::delete,
                )
            } else {
                CardContent(
                    state = current,
                    onBack = navigator::navigateBack,
                    onFlag = viewModel::requestBudgetFlag,
                    onLoadMore = viewModel::loadMore,
                    onOpenOperation = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
                    onOpenOccurrence = { openedKey = it },
                    onPost = ::post,
                    onSkip = viewModel::skip,
                    onToggleSchedule = viewModel::toggleSchedule,
                    onCreateRule = { navigator.navigateTo(RecurringFormRoute(loanAccountId = accountId)) },
                    onOpenRules = { navigator.navigateTo(RecurringRoute) },
                    onOpenSchedule = { navigator.navigateTo(LoanScheduleRoute(accountId)) },
                )
                val opened = current.planned?.rows?.filterIsInstance<AccountPlannedRow.Recurring>()?.firstOrNull { it.key == openedKey }
                if (opened != null) {
                    ModalBottomSheet(
                        onDismissRequest = { openedKey = null },
                        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                        containerColor = MonetaTheme.colors.surfaceContainerLow,
                        scrimColor = MonetaTheme.colors.scrim,
                        shape = MtShapes.sheet,
                        dragHandle = null,
                    ) {
                        DialogSystemBars()
                        PlannedSheetContent(
                            ui = opened.sheet,
                            onPost = { openedKey = null; post(opened.row.key) },
                            onSkip = { openedKey = null; viewModel.skip(opened.row.key) },
                            onRule = {
                                openedKey = null
                                navigator.navigateTo(RecurringFormRoute(recurringId = opened.row.key.recurringOperationId.value.toString()))
                            },
                            onEdit = {
                                openedKey = null
                                navigator.navigateTo(
                                    OperationEditorRoute(
                                        recurringId = opened.row.key.recurringOperationId.value.toString(),
                                        occurrenceDate = opened.row.key.date.toString(),
                                        editPlanned = true,
                                    ),
                                )
                            },
                        )
                    }
                }
                MtFabStack(
                    mainText = "Изменить",
                    mainIcon = "edit",
                    onMain = viewModel::startEdit,
                    items = cardFabItems,
                    expanded = menuExpanded,
                    onExpandedChange = { menuExpanded = it },
                )
                current.confirmBudgetChange?.let {
                    AlertDialog(
                        onDismissRequest = viewModel::dismissBudgetChange,
                        title = { Text("Пересчитать бюджет?") },
                        text = { Text("У счёта есть операции — бюджет прошлых месяцев пересчитается.") },
                        confirmButton = { MtButton("Изменить", viewModel::confirmBudgetChange, variant = ButtonVariant.Text) },
                        dismissButton = { MtButton("Отмена", viewModel::dismissBudgetChange, variant = ButtonVariant.Text) },
                    )
                }
            }
        }
        // 96 above the screen bottom like the FAB stack of the canvas; above the «⋮» too when it is there.
        val editing = (state as? AccountCardUiState.Content)?.editing == true
        val withMenu = cardFabItems.isNotEmpty() || editing
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (withMenu) 144.dp else 96.dp))
    }
}

@Composable
private fun NotFoundContent(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
            HeaderIconButton("arrow_back", "Назад", onBack)
        }
        Text(
            AccountErrors.NOT_FOUND,
            style = MonetaTheme.typography.bodyLarge,
            color = MonetaTheme.colors.onSurfaceVariant,
            modifier = Modifier.padding(Spacing.space4),
        )
    }
}

@Composable
private fun CardContent(
    state: AccountCardUiState.Content,
    onBack: () -> Unit,
    onFlag: (Boolean) -> Unit,
    onLoadMore: () -> Unit,
    onOpenOperation: (app.moneta.core.model.operation.OperationId) -> Unit,
    onOpenOccurrence: (String) -> Unit,
    onPost: (OccurrenceKey) -> Unit,
    onSkip: (OccurrenceKey) -> Unit,
    onToggleSchedule: () -> Unit,
    onCreateRule: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenSchedule: () -> Unit,
) {
    val colors = MonetaTheme.colors
    val account = state.account
    val plan = state.plan
    val loan = plan as? CardPlan.Loan
    val listState = rememberLazyListState()
    val hasMore by rememberUpdatedState(state.hasMore)
    LaunchedEffect(listState) {
        // Once per list length: the next page arrives, the list grows, and the end has to come near again.
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (info.totalItemsCount > 0 && last >= info.totalItemsCount - LOAD_AHEAD_ITEMS && hasMore) info.totalItemsCount else -1
        }
            .distinctUntilChanged()
            .filter { it >= 0 }
            .collect { onLoadMore() }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderIconButton("arrow_back", "Назад", onBack)
            Text(account.name, style = MonetaTheme.typography.titleLarge, color = colors.onSurface, maxLines = 1, modifier = Modifier.weight(1f))
        }
        LazyColumn(Modifier.weight(1f), state = listState) {
            item {
                Column(
                    Modifier.padding(horizontal = Spacing.space4),
                    verticalArrangement = Arrangement.spacedBy(Spacing.space3),
                ) {
                    Card(verticalGap = Spacing.space1) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (loan?.progress != null) "Осталось выплатить" else "Баланс",
                                style = MonetaTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (!account.inBudget) BudgetLabel("вне бюджета")
                        }
                        val progress = loan?.progress
                        if (progress != null) {
                            Amount(progress.remaining, AmountKind.Balance, style = MonetaTheme.amountTypography.large)
                        } else {
                            Amount(state.balance, AmountKind.Balance, style = MonetaTheme.amountTypography.large)
                        }
                        state.convertedBalance?.let {
                            Text(
                                withCurrencyGlyphs(approxToday(it)),
                                style = MonetaTheme.amountTypography.small,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Text(withCurrencyGlyphs(state.subtitle), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        if (progress != null) {
                            ProgressBar(progress.fraction, Modifier.padding(top = Spacing.space2))
                            Text(withCurrencyGlyphs(progress.caption), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    when (plan) {
                        is CardPlan.GoalOnly -> GoalBlock(plan.goal)
                        is CardPlan.Deposit -> {
                            plan.goal?.let { GoalBlock(it) }
                            DepositBlock(plan, onToggleSchedule)
                        }
                        is CardPlan.Loan -> LoanBlocks(plan, onCreateRule, onOpenRules, onOpenSchedule)
                        null -> Unit
                    }
                    Card(verticalGap = Spacing.space3) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space3)) {
                            Column(Modifier.weight(1f)) {
                                Text("Учитывать в бюджете", style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
                                Text(budgetFlagHint(account.inBudget), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            Switch(checked = account.inBudget, onCheckedChange = onFlag)
                        }
                        InfoPlate(budgetFlagInfo(account.inBudget))
                        state.t13Note?.let { InfoPlate(it) }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space2, top = Spacing.space4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("История операций", style = MonetaTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
                }
            }
            val planned = state.planned
            if (planned != null) {
                item(key = "planned-header") {
                    ListHeader(
                        title = "Запланировано · ${planned.rows.size}",
                        planned = true,
                        trailing = formatAmount(planned.total, AmountSign.Auto),
                    )
                }
                items(planned.rows, key = { it.key }) { item ->
                    when (item) {
                        is AccountPlannedRow.Future -> PlannedOperationRow(
                            title = item.row.title,
                            subtitle = item.row.subtitle,
                            icon = item.row.avatar.iconName,
                            badge = item.badge,
                            amount = item.row.amount,
                            onClick = { onOpenOperation(item.row.id) },
                            onSkip = null,
                            onPost = null,
                            amountKind = item.row.amountKind,
                        )
                        is AccountPlannedRow.Recurring -> {
                            val row = item.row
                            PlannedOperationRow(
                                title = row.title,
                                subtitle = row.subtitle,
                                icon = row.icon,
                                badge = row.badge,
                                amount = row.amount,
                                onClick = { onOpenOccurrence(item.key) },
                                onSkip = if (row.actionable) ({ onSkip(row.key) }) else null,
                                onPost = if (row.actionable) ({ onPost(row.key) }) else null,
                                amountKind = row.amountKind,
                                badgeLate = row.overdue,
                            )
                        }
                    }
                }
            }
            if (state.operations.isEmpty() && planned == null) {
                item {
                    Text(
                        "Операций по счёту пока нет",
                        style = MonetaTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(Spacing.space4),
                    )
                }
            }
            state.operations.forEach { day ->
                item(key = "day-${day.header}") { ListHeader(title = day.header) }
                items(day.rows, key = { it.id.value.toString() }) { row ->
                    OperationRow(
                        title = row.title,
                        subtitle = row.subtitle,
                        avatar = row.avatar,
                        amount = row.amount,
                        amountKind = row.amountKind,
                        onClick = { onOpenOperation(row.id) },
                    )
                }
            }
            item { Box(Modifier.height(88.dp)) }
        }
    }
}

@Composable
private fun Card(verticalGap: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MtShapes.lg)
            .background(MonetaTheme.colors.surfaceContainerLow)
            .padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(verticalGap),
    ) { content() }
}
