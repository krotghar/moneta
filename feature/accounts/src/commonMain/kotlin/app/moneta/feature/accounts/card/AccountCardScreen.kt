package app.moneta.feature.accounts.card

import app.moneta.core.designsystem.component.rememberMtDone
import app.moneta.core.designsystem.component.LocalLeaveGuard
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtOrdinaryKeys
import app.moneta.core.designsystem.component.PlannedSheetContent
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.navigation.RecurringFormRoute
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.Amount
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.BudgetLabel
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.MtCardCloseButton
import app.moneta.core.designsystem.component.MtFabStack
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.rememberMtFormState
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
import app.moneta.core.model.account.AccountType
import app.moneta.core.navigation.LoanScheduleRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.RecurringRoute
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.ReconcileRoute
import app.moneta.core.model.account.hasBankStatement
import app.moneta.feature.accounts.editor.AccountFormContent
import app.moneta.feature.accounts.editor.SaveResult
import app.moneta.feature.accounts.goals.AccountGoalsViewModel
import app.moneta.feature.accounts.goals.GoalsBlock
import app.moneta.feature.accounts.goals.GoalsSheetHost
import app.moneta.feature.accounts.logic.AccountErrors
import app.moneta.feature.accounts.logic.approxToday
import app.moneta.feature.accounts.logic.budgetFlagInfo
import app.moneta.feature.accounts.ui.DETAIL_CONTENT_MAX_WIDTH
import app.moneta.feature.accounts.ui.HeaderIconButton
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private const val LOAD_AHEAD_ITEMS = 20

/**
 * Card of an account (`AccountEditorRoute(id)`): balance with the budget badge, goal, one line of deposit interest or
 * of the next loan payment, operations history, editing.
 *
 * In the card of a wide window [onClose] is only for an account that is gone; «×» is the card's own.
 *
 * The FAB is a stack: «Операция» (an expense from this account) and, above it, «⋮» with [cardFabItems]: «Перевод»
 * (into a deposit or a loan, out of the rest),
 * «Сверить с выпиской» for a card or a bank account, «Изменить счёт». The menu closes on «back» through a
 * `NavigationBackHandler`, the snackbar sits at 144 dp above the «⋮».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountCardScreen(navigator: Navigator, accountId: String, onClose: (() -> Unit)? = null) {
    val back: (() -> Unit)? = if (onClose == null) navigator::navigateBack else null
    val id = runCatching { AccountId(Uuid.parse(accountId)) }.getOrNull()
    if (id == null) {
        NotFoundContent(back)
        return
    }
    val viewModel = koinViewModel<AccountCardViewModel>(key = accountId) { parametersOf(id) }
    val state by viewModel.state.collectAsState()
    val goalsViewModel = koinViewModel<AccountGoalsViewModel>(key = "goals-$accountId") { parametersOf(id) }
    val goals by goalsViewModel.state.collectAsState()
    val goalsInput = goalsViewModel.sheetInput
    if (onClose == null) {
        // A screen of its own closes the sheet with itself; in the detail column it stays with the column's view model.
        DisposableEffect(goalsViewModel) { onDispose { goalsViewModel.openSheet(null) } }
    }
    val snackbar = remember { SnackbarHostState() }
    val formState = rememberMtFormState()
    val wide = isWideLayout()
    LaunchedEffect(viewModel) { viewModel.messages.collect { launch { snackbar.showSnackbar(it) } } }
    LaunchedEffect(viewModel) {
        viewModel.saveResults.collect { result ->
            when (result) {
                // Closing the form is the screen's part: it has to be answered while the form is still open.
                is SaveResult.Saved -> formState.saved(viewModel::cancelEdit)
                is SaveResult.Failed -> formState.failed(result.field)
            }
        }
    }
    LaunchedEffect(goalsViewModel) { goalsViewModel.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(viewModel) {
        viewModel.skipped.collect { key ->
            val result = snackbar.showSnackbar("Пропущено", actionLabel = "Вернуть", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) viewModel.unskip(key)
        }
    }
    var openedKey by remember { mutableStateOf<String?>(null) }
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    val accountType = (state as? AccountCardUiState.Content)?.account?.type
    val hasBankStatement = accountType?.hasBankStatement() == true
    var budgetSheetVisible by rememberSaveable { mutableStateOf(false) }
    val cardFabItems = buildList {
        add(FabMenuItem("Перевод", "swap_horiz") {
            menuExpanded = false
            navigator.navigateTo(transferRoute(accountId, accountType))
        })
        if (hasBankStatement) {
            add(FabMenuItem("Сверить с выпиской", "compare_arrows") { menuExpanded = false; navigator.navigateTo(ReconcileRoute(accountId)) })
        }
        add(FabMenuItem("Изменить счёт", "edit") { menuExpanded = false; viewModel.startEdit() })
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = menuExpanded,
        onBackCompleted = { menuExpanded = false },
    )
    fun post(key: OccurrenceKey) = navigator.navigateTo(
        OperationEditorRoute(recurringId = key.recurringOperationId.value.toString(), occurrenceDate = key.date.toString()),
    )
    val done = rememberMtDone(navigator::navigateBack)
    LaunchedEffect(viewModel) { viewModel.closed.collect { onClose?.invoke() ?: done() } }
    Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        when (val current = state) {
            AccountCardUiState.Loading -> Unit
            AccountCardUiState.NotFound -> NotFoundContent(back)
            is AccountCardUiState.Content -> if (current.editing) {
                val guard = LocalLeaveGuard.current
                val leave = { if (wide || guard == null) viewModel.cancelEdit() else guard.leave(viewModel::cancelEdit) }
                NavigationBackHandler(
                    state = rememberNavigationEventState(NavigationEventInfo.None),
                    // The wide form has its own, which asks about what was typed.
                    isBackEnabled = !wide,
                    onBackCompleted = leave,
                )
                AccountFormContent(
                    title = "Изменить счёт",
                    initial = current.form,
                    today = current.today,
                    onSave = viewModel::save,
                    onBack = leave,
                    inPane = onClose != null,
                    contentMaxWidth = if (onClose != null) DETAIL_CONTENT_MAX_WIDTH else Dp.Unspecified,
                    onArchiveToggle = if (current.account.archived) viewModel::unarchive else viewModel::archive,
                    onDelete = viewModel::delete,
                    draft = viewModel.draft,
                    formState = formState,
                    hasOperations = current.hasOperations,
                )
            } else {
                CardContent(
                    state = current,
                    onBack = back,
                    contentMaxWidth = if (onClose != null) DETAIL_CONTENT_MAX_WIDTH else Dp.Unspecified,
                    onBudgetBadge = { budgetSheetVisible = true },
                    onLoadMore = viewModel::loadMore,
                    onOpenOperation = { navigator.navigateTo(OperationEditorRoute(it.value.toString())) },
                    onOpenOccurrence = { openedKey = it },
                    onPost = ::post,
                    onSkip = viewModel::skip,
                    onToggleSchedule = viewModel::toggleSchedule,
                    onCreateRule = { navigator.navigateTo(RecurringFormRoute(loanAccountId = accountId)) },
                    onOpenRules = { navigator.navigateTo(RecurringRoute) },
                    onOpenSchedule = { navigator.navigateTo(LoanScheduleRoute(accountId)) },
                    goals = { goals?.let { GoalsBlock(it, goalsViewModel::openSheet) } },
                )
                val goalsUi = goals
                val sheet = goalsInput.sheet
                if (goalsUi != null && sheet != null) {
                    GoalsSheetHost(
                        goalsUi,
                        sheet,
                        goalsInput,
                        onOpen = goalsViewModel::openSheet,
                        onDismiss = { goalsViewModel.openSheet(null) },
                        actions = goalsViewModel,
                    )
                }
                val opened = current.planned?.rows?.filterIsInstance<AccountPlannedRow.Recurring>()?.firstOrNull { it.key == openedKey }
                if (opened != null) {
                    MtAdaptiveSheet(onDismissRequest = { openedKey = null }, showDragHandle = false) {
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
                    mainText = "Операция",
                    mainIcon = "add",
                    onMain = { menuExpanded = false; navigator.navigateTo(OperationEditorRoute(prefillAccountId = accountId, prefillKind = "EXPENSE")) },
                    items = cardFabItems,
                    expanded = menuExpanded,
                    onExpandedChange = { menuExpanded = it },
                )
                if (budgetSheetVisible) {
                    BudgetFlagSheet(current.account.inBudget, current.t13Note, onDismiss = { budgetSheetVisible = false })
                }
            }
        }
        (state as? AccountCardUiState.Content)?.confirmBudgetChange?.let {
            MtOrdinaryKeys()
            AlertDialog(
                onDismissRequest = viewModel::dismissBudgetChange,
                title = { Text("Пересчитать бюджет?") },
                text = { Text("У счёта есть операции — бюджет прошлых месяцев пересчитается.") },
                confirmButton = { MtButton("Изменить", viewModel::confirmBudgetChange, variant = ButtonVariant.Text) },
                dismissButton = { MtButton("Отмена", viewModel::dismissBudgetChange, variant = ButtonVariant.Text) },
            )
        }
        // Above the FAB stack with its «⋮», like the canvas; the form has a stack too.
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 144.dp))
    }
}

@Composable
private fun NotFoundContent(onBack: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
            onBack?.let { HeaderIconButton("arrow_back", "Назад", it) }
            Spacer(Modifier.weight(1f))
            MtCardCloseButton()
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
    onBack: (() -> Unit)?,
    contentMaxWidth: Dp,
    onBudgetBadge: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenOperation: (app.moneta.core.model.operation.OperationId) -> Unit,
    onOpenOccurrence: (String) -> Unit,
    onPost: (OccurrenceKey) -> Unit,
    onSkip: (OccurrenceKey) -> Unit,
    onToggleSchedule: () -> Unit,
    onCreateRule: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenSchedule: () -> Unit,
    goals: @Composable () -> Unit,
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
    Column(Modifier.widthIn(max = contentMaxWidth).fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Spacing.space1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) HeaderIconButton("arrow_back", "Назад", onBack) else Spacer(Modifier.width(Spacing.space3))
            Text(account.name, style = MonetaTheme.typography.titleLarge, color = colors.onSurface, maxLines = 1, modifier = Modifier.weight(1f))
            MtCardCloseButton()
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
                            Box(
                                Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(MtShapes.sm)
                                    .clickable(role = Role.Button, onClickLabel = "Что это значит", onClick = onBudgetBadge),
                                contentAlignment = Alignment.Center,
                            ) {
                                BudgetLabel(if (account.inBudget) "в бюджете" else OFF_BUDGET_BADGE)
                            }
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
                    goals()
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
                        "Операций по счёту пока нет — добавьте первую кнопкой «Операция»",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BudgetFlagSheet(inBudget: Boolean, t13Note: String?, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    MtAdaptiveSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space6),
            verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            Text(if (inBudget) "Счёт в бюджете" else "Счёт вне бюджета", style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
            Text(budgetFlagInfo(inBudget), style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            t13Note?.let { Text(withCurrencyGlyphs(it), style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
            Text(BUDGET_FLAG_WHERE, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

/** Money goes into a deposit or a loan (a top-up, a payment) and out of the other accounts. */
internal fun transferRoute(accountId: String, type: AccountType?): OperationEditorRoute =
    if (type == AccountType.DEPOSIT || type == AccountType.LOAN) {
        OperationEditorRoute(prefillKind = "TRANSFER", prefillToAccountId = accountId)
    } else {
        OperationEditorRoute(prefillKind = "TRANSFER", prefillAccountId = accountId)
    }

private const val OFF_BUDGET_BADGE = "вне бюджета"
private const val BUDGET_FLAG_WHERE = "Поменять — «⋮» → «Изменить счёт» → «Учитывать в бюджете»."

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
