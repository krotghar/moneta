package app.moneytracker.feature.accounts.list

import androidx.compose.foundation.background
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneytracker.core.designsystem.component.AccountRow
import app.moneytracker.core.designsystem.component.Amount
import app.moneytracker.core.designsystem.component.AmountKind
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.FabMenuItem
import app.moneytracker.core.designsystem.component.ListHeader
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtFabMenu
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.currencySymbol
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.navigation.AccountEditorRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.feature.accounts.logic.AccountGroup
import app.moneytracker.feature.accounts.logic.AccountItem
import app.moneytracker.feature.accounts.logic.AccountsSummary
import org.koin.compose.viewmodel.koinViewModel

internal const val OFF_BUDGET_LABEL = "вне бюджета"

@Composable
fun AccountsScreen(navigator: Navigator) {
    val viewModel = koinViewModel<AccountsViewModel>()
    val state by viewModel.state.collectAsState()
    var menuExpanded by rememberSaveable { mutableStateOf(false) }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = menuExpanded,
        onBackCompleted = { menuExpanded = false },
    )
    Box(Modifier.fillMaxSize()) {
        AccountsContent(
            state = state,
            onAdd = { navigator.navigateTo(AccountEditorRoute()) },
            onOpen = { navigator.navigateTo(AccountEditorRoute(it.value.toString())) },
        )
        MtFabMenu(
            expanded = menuExpanded,
            onExpandedChange = { menuExpanded = it },
            items = listOf(
                FabMenuItem("Операция", "receipt_long") { navigator.navigateTo(OperationEditorRoute()) },
                FabMenuItem("Счёт", "account_balance_wallet") { navigator.navigateTo(AccountEditorRoute()) },
            ),
        )
    }
}

@Composable
private fun AccountsContent(state: AccountsUiState, onAdd: () -> Unit, onOpen: (AccountId) -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space4, end = Spacing.space1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Счета", style = MoneyTrackerTheme.typography.headlineSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
        }
        when (state) {
            AccountsUiState.Loading -> Unit
            is AccountsUiState.Content -> AccountsList(state, onAdd, onOpen)
        }
    }
}

@Composable
private fun AccountsList(state: AccountsUiState.Content, onAdd: () -> Unit, onOpen: (AccountId) -> Unit) {
    val summary = state.summary
    var hiddenExpanded by rememberSaveable { mutableStateOf(false) }
    val isEmpty = summary.inBudget.items.isEmpty() && summary.offBudget.items.isEmpty() && summary.hidden.isEmpty()
    LazyColumn(Modifier.fillMaxSize()) {
        item { TotalCard(state) }
        if (isEmpty) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(Spacing.space6),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.space3),
                ) {
                    Text("Счетов пока нет", style = MoneyTrackerTheme.typography.bodyLarge, color = MoneyTrackerTheme.colors.onSurfaceVariant)
                    MtButton("Добавить счёт", onAdd, icon = "add")
                }
            }
        }
        group(summary.inBudget, "В бюджете", "donut_large", true, onOpen)
        group(summary.offBudget, "Вне бюджета", "visibility", false, onOpen)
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
            if (hiddenExpanded) rows(summary.hidden, onOpen)
        }
        item { Spacer(Modifier.height(88.dp)) }
    }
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
            iconTint = if (primaryIcon) MoneyTrackerTheme.colors.primary else androidx.compose.ui.graphics.Color.Unspecified,
            trailing = formatAmount(group.total, AmountSign.Auto),
        )
    }
    rows(group.items, onOpen)
}

private fun androidx.compose.foundation.lazy.LazyListScope.rows(items: List<AccountItem>, onOpen: (AccountId) -> Unit) {
    items(items, key = { it.id.value.toString() }) { item ->
        AccountRow(
            name = item.name,
            subtitle = item.subtitle,
            icon = item.icon,
            balance = item.balance,
            onClick = { onOpen(item.id) },
            convertedBalance = item.converted,
            budgetLabel = if (item.offBudgetLabel) OFF_BUDGET_LABEL else null,
        )
    }
}

@Composable
private fun TotalCard(state: AccountsUiState.Content) {
    val colors = MoneyTrackerTheme.colors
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
        Text("Всего в основной валюте", style = MoneyTrackerTheme.typography.labelMedium, color = colors.onPrimaryContainer)
        Amount(
            money = summary.total,
            kind = AmountKind.Balance,
            style = MoneyTrackerTheme.amountTypography.large,
            color = colors.onPrimaryContainer,
        )
        if (!state.mainCurrencyChosen) {
            CardCaption("Основная валюта не выбрана — итог в ${currencySymbol(state.mainCurrency)}", null)
        }
        summary.ratesCaption?.let { CardCaption(it, "sync") }
        missingRatesText(summary)?.let {
            Text(it, style = MoneyTrackerTheme.typography.bodySmall, color = MoneyTrackerTheme.extendedColors.budgetWarn)
        }
    }
}

@Composable
private fun CardCaption(text: String, icon: String?) {
    val color = MoneyTrackerTheme.colors.onPrimaryContainer
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) MtIcon(icon, size = 14.dp, tint = color)
        Text(withCurrencyGlyphs(text), style = MoneyTrackerTheme.typography.bodySmall, color = color)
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
