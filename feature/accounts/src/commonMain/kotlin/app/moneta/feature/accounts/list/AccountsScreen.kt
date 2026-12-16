package app.moneta.feature.accounts.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.designsystem.component.AccountGoalStrip
import app.moneta.core.designsystem.component.AccountRow
import app.moneta.core.designsystem.component.Amount
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtFabMenu
import app.moneta.core.designsystem.component.MtListDetail
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.navigation.AccountEditorRoute
import app.moneta.core.navigation.BudgetRoute
import app.moneta.core.navigation.DebtEntryRoute
import app.moneta.core.navigation.DebtsRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.feature.accounts.logic.AccountGroup
import app.moneta.feature.accounts.logic.AccountItem
import app.moneta.feature.accounts.logic.AccountsSummary
import app.moneta.feature.accounts.logic.DebtsGroup
import app.moneta.feature.accounts.logic.GAP_EXPLANATION
import app.moneta.feature.accounts.logic.capitalLine
import app.moneta.feature.accounts.logic.equationLine
import app.moneta.feature.accounts.logic.gapLine
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel

internal const val OFF_BUDGET_LABEL = "вне бюджета"
internal const val OWED_TO_ME_TITLE = "Мне должны"
internal const val I_OWE_TITLE = "Я должен"
internal const val ALL_SETTLED_TITLE = "Все рассчитались"
internal const val BUDGET_MONEY_TITLE = "Деньги бюджета"
internal const val OFF_BUDGET_GROUP_TITLE = "Учёт, вне бюджета"

@Composable
fun AccountsScreen(navigator: Navigator) = AccountsScreen(navigator, initialDetail = null)

/**
 * On a wide window the card, the edit form or the new-account form of the selected account is at the right
 * ([AccountsDetail], [initialDetail] seeds it for previews); on a narrow one an account opens as a screen of its own.
 * Narrowing the window keeps the selection: it is not shown there and comes back with the width.
 */
@Composable
internal fun AccountsScreen(navigator: Navigator, initialDetail: AccountsDetail?) {
    val viewModel = koinViewModel<AccountsViewModel>()
    val state by viewModel.state.collectAsState()
    val wide = isWideLayout()
    var detail by rememberSaveable(stateSaver = AccountsDetailSaver) { mutableStateOf(initialDetail) }
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    // Declared before the detail column, so its own handlers (the «⋮» menu, the edit mode) take «back» first.
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = wide && detail != null && !menuExpanded,
        onBackCompleted = { detail = null },
    )
    val content = state as? AccountsUiState.Content
    LaunchedEffect(content) {
        if (content != null) {
            val summary = content.summary
            val ids = (summary.inBudget.items + summary.offBudget.items + summary.hidden).map { it.id.value.toString() }.toSet()
            detail = onAccountsChanged(detail, ids)
        }
    }
    val onNew: () -> Unit = { if (wide) detail = AccountsDetail.New else navigator.navigateTo(AccountEditorRoute()) }
    MtListDetail(
        selected = detail,
        list = {
            Box(Modifier.fillMaxSize()) {
                AccountsContent(
                    state = state,
                    selectedId = (detail as? AccountsDetail.Card)?.accountId.takeIf { wide },
                    onAdd = onNew,
                    onOpen = { id ->
                        if (wide) detail = AccountsDetail.Card(id.value.toString()) else navigator.navigateTo(AccountEditorRoute(id.value.toString()))
                    },
                    onOpenDebts = { navigator.navigateTo(DebtsRoute) },
                    onOpenBudget = { navigator.navigateTo(BudgetRoute()) },
                )
                MtFabMenu(
                    expanded = menuExpanded,
                    onExpandedChange = { menuExpanded = it },
                    items = listOf(
                        FabMenuItem("Операция", "receipt_long") { navigator.navigateTo(OperationEditorRoute()) },
                        FabMenuItem("Долг", "handshake") { navigator.navigateTo(DebtEntryRoute()) },
                        FabMenuItem("Счёт", "account_balance_wallet") { onNew() },
                    ),
                )
            }
        },
        detail = { shown -> AccountsDetailPane(navigator, shown, onClose = { detail = null }, onCreated = { detail = AccountsDetail.Card(it) }) },
        placeholder = { AccountsPlaceholder(onAdd = { detail = AccountsDetail.New }) },
        modifier = Modifier.background(MonetaTheme.colors.surface),
    )
    // Handlers are called last registered first: registered anew when the menu opens, this one takes «back» before the
    // detail column's handlers (its «⋮» menu, the edit mode), which were registered earlier.
    key(menuExpanded) {
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = menuExpanded,
            onBackCompleted = { menuExpanded = false },
        )
    }
}

@Composable
private fun AccountsPlaceholder(onAdd: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(
        Modifier.fillMaxSize().padding(Spacing.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space3, Alignment.CenterVertically),
    ) {
        MtIcon("account_balance_wallet", size = 48.dp, tint = colors.onSurfaceVariant)
        Text("Выберите счёт", style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        MtButton("Добавить счёт", onAdd, icon = "add")
    }
}

@Composable
private fun AccountsContent(
    state: AccountsUiState,
    selectedId: String?,
    onAdd: () -> Unit,
    onOpen: (AccountId) -> Unit,
    onOpenDebts: () -> Unit,
    onOpenBudget: () -> Unit,
) {
    val colors = MonetaTheme.colors
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space4, end = Spacing.space1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Счета", style = MonetaTheme.typography.headlineSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
        }
        when (state) {
            AccountsUiState.Loading -> Unit
            is AccountsUiState.Content -> AccountsList(state, selectedId, onAdd, onOpen, onOpenDebts, onOpenBudget)
        }
    }
}

@Composable
private fun AccountsList(
    state: AccountsUiState.Content,
    selectedId: String?,
    onAdd: () -> Unit,
    onOpen: (AccountId) -> Unit,
    onOpenDebts: () -> Unit,
    onOpenBudget: () -> Unit,
) {
    val summary = state.summary
    var hiddenExpanded by rememberSaveable { mutableStateOf(false) }
    var gapSheetVisible by rememberSaveable { mutableStateOf(false) }
    val isEmpty = summary.inBudget.items.isEmpty() && summary.offBudget.items.isEmpty() && summary.hidden.isEmpty()
    LazyColumn(Modifier.fillMaxSize()) {
        if (!isEmpty) item { BudgetCard(state, onOpenBudget, onExplainGap = { gapSheetVisible = true }) }
        if (isEmpty) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(Spacing.space6),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.space3),
                ) {
                    Text("Счетов пока нет", style = MonetaTheme.typography.bodyLarge, color = MonetaTheme.colors.onSurfaceVariant)
                    MtButton("Добавить счёт", onAdd, icon = "add")
                }
            }
        }
        group(summary.inBudget, "В бюджете", "donut_large", true, selectedId, onOpen)
        group(summary.offBudget, OFF_BUDGET_GROUP_TITLE, "account_balance", false, selectedId, onOpen)
        summary.debts?.let { debts -> debtsGroup(debts, state.mainCurrency, onOpenDebts) }
        if (summary.hidden.isNotEmpty()) {
            item {
                MtButton(
                    "Скрытые и закрытые · ${summary.hidden.size}",
                    { hiddenExpanded = !hiddenExpanded },
                    modifier = Modifier.padding(horizontal = Spacing.space2, vertical = Spacing.space2),
                    variant = ButtonVariant.Text,
                    icon = if (hiddenExpanded) "visibility" else "visibility_off",
                )
            }
            if (hiddenExpanded) rows(summary.hidden, selectedId, onOpen, withBudgetLabel = true)
        }
        capitalLine(summary)?.let { line ->
            item {
                Text(
                    withCurrencyGlyphs(line),
                    style = MonetaTheme.typography.bodySmall,
                    color = MonetaTheme.colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.space4, vertical = Spacing.space3),
                )
            }
        }
        item { Spacer(Modifier.height(88.dp)) }
    }
    val gap = summary.budget?.gap
    if (gapSheetVisible && gap != null) GapSheet(gap, onDismiss = { gapSheetVisible = false })
}

private fun androidx.compose.foundation.lazy.LazyListScope.group(
    group: AccountGroup,
    title: String,
    icon: String,
    primaryIcon: Boolean,
    selectedId: String?,
    onOpen: (AccountId) -> Unit,
) {
    if (group.items.isEmpty()) return
    item {
        ListHeader(
            title = title,
            icon = icon,
            iconTint = if (primaryIcon) MonetaTheme.colors.primary else androidx.compose.ui.graphics.Color.Unspecified,
            trailing = formatAmount(group.total, AmountSign.Auto),
        )
    }
    rows(group.items, selectedId, onOpen, withBudgetLabel = false)
}

private fun androidx.compose.foundation.lazy.LazyListScope.debtsGroup(debts: DebtsGroup, main: CurrencyCode, onOpen: () -> Unit) {
    item {
        ListHeader(title = "Долги", icon = "handshake", trailing = formatAmount(debts.net, AmountSign.Explicit))
    }
    if (debts.allSettled) {
        item {
            AccountRow(name = ALL_SETTLED_TITLE, subtitle = "", icon = "done_all", balance = Money.zero(main), onClick = onOpen)
        }
        return
    }
    if (debts.owedToMe.amountMinor != 0L || debts.namesOwedToMe.isNotEmpty()) {
        item {
            AccountRow(OWED_TO_ME_TITLE, debts.namesOwedToMe, "call_made", debts.owedToMe, onOpen)
        }
    }
    if (debts.iOwe.amountMinor != 0L || debts.namesIOwe.isNotEmpty()) {
        item {
            AccountRow(I_OWE_TITLE, debts.namesIOwe, "call_received", -debts.iOwe, onOpen)
        }
    }
}

/** [withBudgetLabel]: the «вне бюджета» chip, needed only where the group does not say it (hidden accounts). */
private fun androidx.compose.foundation.lazy.LazyListScope.rows(
    items: List<AccountItem>,
    selectedId: String?,
    onOpen: (AccountId) -> Unit,
    withBudgetLabel: Boolean,
) {
    items(items, key = { it.id.value.toString() }) { item ->
        AccountRow(
            name = item.name,
            subtitle = item.subtitle,
            icon = item.icon,
            balance = item.balance,
            onClick = { onOpen(item.id) },
            modifier = if (item.id.value.toString() == selectedId) {
                Modifier.background(MonetaTheme.colors.secondaryContainer).semantics { selected = true }
            } else {
                Modifier
            },
            convertedBalance = item.converted,
            budgetLabel = if (withBudgetLabel && item.offBudgetLabel) OFF_BUDGET_LABEL else null,
            goal = item.goal?.let { strip -> { AccountGoalStrip(strip.fraction, strip.caption) } },
            neutralBalance = item.neutralBalance,
        )
    }
}

/**
 * The gap once it has held for a moment: a balance changes a beat before the budget is recounted, and the warning
 * should not blink in between. It hides at once.
 */
@Composable
private fun settledGap(gap: Money?): Money? {
    var settled by remember { mutableStateOf(gap) }
    LaunchedEffect(gap) {
        if (gap == null) {
            settled = null
        } else if (gap != settled) {
            delay(GAP_SETTLE_MILLIS)
            settled = gap
        }
    }
    return settled
}

private const val GAP_SETTLE_MILLIS = 1_500L

@Composable
private fun BudgetCard(state: AccountsUiState.Content, onOpenBudget: () -> Unit, onExplainGap: () -> Unit) {
    val colors = MonetaTheme.colors
    val summary = state.summary
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.space4)
            .clip(MtShapes.lg)
            .background(colors.primaryContainer)
            .padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Text(BUDGET_MONEY_TITLE, style = MonetaTheme.typography.labelMedium, color = colors.onPrimaryContainer)
        Amount(
            money = summary.inBudget.total,
            kind = AmountKind.Balance,
            style = MonetaTheme.amountTypography.large,
            color = colors.onPrimaryContainer,
        )
        summary.budget?.let { equation ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MtShapes.sm)
                    .clickable(role = Role.Button, onClickLabel = "Открыть бюджет", onClick = onOpenBudget)
                    .padding(vertical = Spacing.space1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    withCurrencyGlyphs(equationLine(equation)),
                    style = MonetaTheme.typography.bodyMedium,
                    color = colors.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                MtIcon("chevron_right", size = 20.dp, tint = colors.onPrimaryContainer)
            }
            settledGap(equation.gap)?.let { gap ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MtShapes.sm)
                        .clickable(role = Role.Button, onClickLabel = "Почему", onClick = onExplainGap)
                        .padding(vertical = Spacing.space1),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.space1),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MtIcon("warning", size = 16.dp, tint = MonetaTheme.extendedColors.budgetWarn)
                    Text(
                        withCurrencyGlyphs(gapLine(gap)),
                        style = MonetaTheme.typography.bodySmall,
                        color = MonetaTheme.extendedColors.budgetWarn,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        if (!state.mainCurrencyChosen) {
            CardCaption("Основная валюта не выбрана — итог в ${currencySymbol(state.mainCurrency)}", null)
        }
        summary.ratesCaption?.let { CardCaption(it, "sync") }
        missingRatesText(summary)?.let {
            Text(it, style = MonetaTheme.typography.bodySmall, color = MonetaTheme.extendedColors.budgetWarn)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GapSheet(gap: Money, onDismiss: () -> Unit) {
    val colors = MonetaTheme.colors
    MtAdaptiveSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space6),
            verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            Text(withCurrencyGlyphs(gapLine(gap)), style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
            GAP_EXPLANATION.forEach { Text(it, style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
        }
    }
}

@Composable
private fun CardCaption(text: String, icon: String?) {
    val color = MonetaTheme.colors.onPrimaryContainer
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) MtIcon(icon, size = 14.dp, tint = color)
        Text(withCurrencyGlyphs(text), style = MonetaTheme.typography.bodySmall, color = color)
    }
}

private fun missingRatesText(summary: AccountsSummary): String? {
    val codes = summary.missingRates.map { it.value }
    return when (codes.size) {
        0 -> null
        1 -> "Нет курса ${codes.single()} — счёт не вошёл в итог"
        else -> "Нет курсов ${codes.joinToString(", ")} — счета не вошли в итог"
    }
}
