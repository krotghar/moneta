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
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtSkeleton
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.countLabel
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
import app.moneta.feature.accounts.navigation.AccountsSlots
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel

internal const val OFF_BUDGET_LABEL = "вне бюджета"
internal const val OWED_TO_ME_TITLE = Words.OWED_TO_ME
internal const val I_OWE_TITLE = Words.I_OWE
internal const val ALL_SETTLED_TITLE = "Все рассчитались"
internal const val BUDGET_MONEY_TITLE = "Деньги бюджета"
internal const val OFF_BUDGET_GROUP_TITLE = "Учёт, вне бюджета"

@Composable
fun AccountsScreen(navigator: Navigator, slots: AccountsSlots = AccountsSlots()) =
    AccountsScreen(navigator, initialDetail = null, slots = slots)

/**
 * On a wide window a table with the card or a form of the chosen record at the right ([AccountsDetail] in an
 * [MtCardLayout], [initialDetail] seeds it for previews); on a narrow one a list, and an account opens as a screen of its
 * own. Narrowing the window keeps the selection: it is not shown there and comes back with the width.
 */
@Composable
internal fun AccountsScreen(navigator: Navigator, initialDetail: AccountsDetail?, slots: AccountsSlots = AccountsSlots()) {
    val viewModel = koinViewModel<AccountsViewModel>()
    val state by viewModel.state.collectAsState()
    val wide = isWideLayout()
    val card = rememberMtCardState(AccountsDetailSaver, initialDetail)
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    val content = state as? AccountsUiState.Content
    LaunchedEffect(content) {
        if (content != null) {
            val summary = content.summary
            val ids = (summary.inBudget.items + summary.offBudget.items + summary.hidden).map { it.id.value.toString() }.toSet()
            val kept = onAccountsChanged(card.shown, ids)
            if (kept != card.shown) card.replace(kept)
        }
    }
    MtCardLayout(
        state = card,
        main = {
            if (wide) {
                AccountsTable(state, card, navigator, slots)
            } else {
                Box(Modifier.fillMaxSize()) {
                    AccountsContent(
                        state = state,
                        onAdd = { navigator.navigateTo(AccountEditorRoute()) },
                        onOpen = { navigator.navigateTo(AccountEditorRoute(it.value.toString())) },
                        onOpenDebts = { navigator.navigateTo(DebtsRoute) },
                        onOpenBudget = { navigator.navigateTo(BudgetRoute()) },
                    )
                    MtFabMenu(
                        expanded = menuExpanded,
                        onExpandedChange = { menuExpanded = it },
                        items = listOf(
                            FabMenuItem("Операция", "receipt_long") { navigator.navigateTo(OperationEditorRoute()) },
                            FabMenuItem("Долг", "handshake") { navigator.navigateTo(DebtEntryRoute()) },
                            FabMenuItem("Счёт", "account_balance_wallet") { navigator.navigateTo(AccountEditorRoute()) },
                        ),
                    )
                }
            }
        },
        card = { shown -> AccountsDetailPane(navigator, shown, card, slots) },
        empty = { AccountsEmptyCard(state) },
        modifier = Modifier.background(MonetaTheme.colors.surface),
    )
    // Handlers are called last registered first: registered anew when the menu opens, this one takes «back» before the
    // card's handlers (its «⋮» menu, the edit mode), which were registered earlier.
    key(menuExpanded) {
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = menuExpanded,
            onBackCompleted = { menuExpanded = false },
        )
    }
}

@Composable
private fun AccountsContent(
    state: AccountsUiState,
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
            AccountsUiState.Loading -> MtSkeleton(SkeletonKind.Cards)
            is AccountsUiState.Content -> AccountsList(state, onAdd, onOpen, onOpenDebts, onOpenBudget)
        }
    }
}

@Composable
private fun AccountsList(
    state: AccountsUiState.Content,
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
        group(summary.inBudget, "В бюджете", "donut_large", true, onOpen)
        group(summary.offBudget, OFF_BUDGET_GROUP_TITLE, "account_balance", false, onOpen)
        summary.debts?.let { debts -> debtsGroup(debts, state.mainCurrency, onOpenDebts) }
        if (summary.hidden.isNotEmpty()) {
            item {
                MtButton(
                    countLabel(Words.HIDDEN_ACCOUNTS, summary.hidden.size),
                    { hiddenExpanded = !hiddenExpanded },
                    modifier = Modifier.padding(horizontal = Spacing.space2, vertical = Spacing.space2),
                    variant = ButtonVariant.Text,
                    icon = if (hiddenExpanded) "visibility" else "visibility_off",
                )
            }
            if (hiddenExpanded) rows(summary.hidden, onOpen, withBudgetLabel = true)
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
    rows(group.items, onOpen, withBudgetLabel = false)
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
internal fun settledGap(gap: Money?): Money? {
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

internal fun missingRatesText(summary: AccountsSummary): String? {
    val codes = summary.missingRates.map { it.value }
    return when (codes.size) {
        0 -> null
        1 -> "Нет курса ${codes.single()} — счёт не вошёл в итог"
        else -> "Нет курсов ${codes.joinToString(", ")} — счета не вошли в итог"
    }
}
