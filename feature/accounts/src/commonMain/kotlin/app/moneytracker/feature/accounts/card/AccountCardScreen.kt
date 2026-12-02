package app.moneytracker.feature.accounts.card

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
import app.moneytracker.core.designsystem.component.Amount
import app.moneytracker.core.designsystem.component.AmountKind
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.ListHeader
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtExtendedFab
import app.moneytracker.core.designsystem.component.OperationRow
import app.moneytracker.core.designsystem.component.PlannedOperationRow
import app.moneytracker.core.designsystem.component.iconName
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.feature.accounts.editor.AccountFormContent
import app.moneytracker.feature.accounts.logic.AccountErrors
import app.moneytracker.feature.accounts.logic.approxToday
import app.moneytracker.feature.accounts.logic.budgetFlagHint
import app.moneytracker.feature.accounts.logic.budgetFlagInfo
import app.moneytracker.feature.accounts.ui.HeaderIconButton
import app.moneytracker.feature.accounts.ui.InfoPlate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

private const val LOAD_AHEAD_ITEMS = 20

/** Card of an account (`AccountEditorRoute(id)`): balance, budget flag, operations history, editing. */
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
    LaunchedEffect(viewModel) { viewModel.closed.collect { navigator.navigateBack() } }
    Box(Modifier.fillMaxSize().background(MoneyTrackerTheme.colors.surface)) {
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
                )
                MtExtendedFab("Изменить", viewModel::startEdit, Modifier.align(Alignment.BottomEnd).padding(16.dp), icon = "edit")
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
        // 96 above the screen bottom like the FAB stack of the canvas; above the «⋮» too while editing.
        val editing = (state as? AccountCardUiState.Content)?.editing == true
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (editing) 144.dp else 96.dp))
    }
}

@Composable
private fun NotFoundContent(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MoneyTrackerTheme.colors.surface)) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
            HeaderIconButton("arrow_back", "Назад", onBack)
        }
        Text(
            AccountErrors.NOT_FOUND,
            style = MoneyTrackerTheme.typography.bodyLarge,
            color = MoneyTrackerTheme.colors.onSurfaceVariant,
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
    onOpenOperation: (app.moneytracker.core.model.operation.OperationId) -> Unit,
) {
    val colors = MoneyTrackerTheme.colors
    val account = state.account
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
            Text(account.name, style = MoneyTrackerTheme.typography.titleLarge, color = colors.onSurface, maxLines = 1, modifier = Modifier.weight(1f))
        }
        LazyColumn(Modifier.weight(1f), state = listState) {
            item {
                Column(
                    Modifier.padding(horizontal = Spacing.space4),
                    verticalArrangement = Arrangement.spacedBy(Spacing.space3),
                ) {
                    Card(verticalGap = Spacing.space1) {
                        Text("Баланс", style = MoneyTrackerTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Amount(state.balance, AmountKind.Balance, style = MoneyTrackerTheme.amountTypography.large)
                        state.convertedBalance?.let {
                            Text(
                                withCurrencyGlyphs(approxToday(it)),
                                style = MoneyTrackerTheme.amountTypography.small,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Text(state.subtitle, style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Card(verticalGap = Spacing.space3) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space3)) {
                            Column(Modifier.weight(1f)) {
                                Text("Учитывать в бюджете", style = MoneyTrackerTheme.typography.titleMedium, color = colors.onSurface)
                                Text(budgetFlagHint(account.inBudget), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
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
                    Text("История операций", style = MoneyTrackerTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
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
                items(planned.rows, key = { "planned-${it.row.id.value}" }) { item ->
                    PlannedOperationRow(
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
                }
            }
            if (state.operations.isEmpty() && planned == null) {
                item {
                    Text(
                        "Операций по счёту пока нет",
                        style = MoneyTrackerTheme.typography.bodyMedium,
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
            .background(MoneyTrackerTheme.colors.surfaceContainerLow)
            .padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(verticalGap),
    ) { content() }
}
