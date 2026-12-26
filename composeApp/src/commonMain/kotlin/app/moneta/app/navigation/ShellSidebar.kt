package app.moneta.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.moneta.core.designsystem.component.MtSidebarAccount
import app.moneta.core.designsystem.component.MtSidebarGroup
import app.moneta.core.designsystem.component.MtSidebarSync
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.SyncButtonKind
import app.moneta.core.model.common.SyncButtonState
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.SyncRoute
import app.moneta.feature.accounts.list.AccountsUiState
import app.moneta.feature.accounts.list.AccountsViewModel
import app.moneta.feature.accounts.logic.AccountGroup
import app.moneta.feature.accounts.logic.AccountsSummary
import org.koin.compose.getKoin

/**
 * The accounts of the side panel: the totals and rates of «Счета», without the budget and the goals, which the panel
 * does not show. Call on a wide window only: a phone does not pay for it.
 */
@Composable
internal fun sidebarAccounts(selected: AccountId?, onAccount: (AccountId) -> Unit): List<MtSidebarGroup> {
    val koin = getKoin()
    val viewModel = viewModel<AccountsViewModel>(
        key = "ShellSidebar",
        factory = viewModelFactory {
            initializer { AccountsViewModel(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get()) }
        },
    )
    val state by viewModel.state.collectAsState()
    val content = state as? AccountsUiState.Content ?: return emptyList()
    return sidebarGroups(content.summary, selected, onAccount)
}

/** Hidden accounts stay out, as does a block without accounts. */
internal fun sidebarGroups(summary: AccountsSummary, selected: AccountId?, onAccount: (AccountId) -> Unit): List<MtSidebarGroup> {
    fun group(title: String, group: AccountGroup) = if (group.items.isEmpty()) {
        null
    } else {
        MtSidebarGroup(
            title = title,
            total = formatAmount(group.total, AmountSign.Auto),
            accounts = group.items.map { item ->
                MtSidebarAccount(
                    name = item.name,
                    amount = formatAmount(item.balance, AmountSign.Auto),
                    onClick = { onAccount(item.id) },
                    negative = item.balance.amountMinor < 0 && !item.neutralBalance,
                    selected = item.id == selected,
                )
            },
        )
    }
    return listOfNotNull(group("В бюджете", summary.inBudget), group("Вне бюджета", summary.offBudget))
}

/** The sync line; a click opens the sync screen in the section open now. `null` — not in a family. */
@Composable
internal fun rememberSidebarSync(state: SyncButtonState?, navigator: Navigator): MtSidebarSync? {
    // Kept across recompositions: the navigator of the section chosen later, not of the one it was made in.
    val current by rememberUpdatedState(navigator)
    return remember(state) {
        state?.let {
            MtSidebarSync(
                icon = it.icon,
                text = it.panelText,
                busy = it.kind == SyncButtonKind.Running,
                error = it.kind == SyncButtonKind.Error || it.kind == SyncButtonKind.Attention,
                onClick = { current.navigateTo(SyncRoute) },
            )
        }
    }
}
