package app.moneta.feature.accounts.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.navigation.AccountEditorRoute
import app.moneta.core.navigation.AccountsRoute
import app.moneta.core.navigation.LoanScheduleRoute
import app.moneta.core.navigation.Navigator
import app.moneta.feature.accounts.card.AccountCardScreen
import app.moneta.feature.accounts.editor.AccountFormScreen
import app.moneta.feature.accounts.list.AccountsScreen
import app.moneta.feature.accounts.schedule.LoanScheduleScreen

fun NavGraphBuilder.accountsGraph(navigator: Navigator, slots: AccountsSlots = AccountsSlots()) {
    composable<AccountsRoute> { AccountsScreen(navigator, slots) }
    composable<AccountEditorRoute> { entry ->
        val accountId = entry.toRoute<AccountEditorRoute>().accountId
        if (accountId == null) AccountFormScreen(navigator) else AccountCardScreen(navigator, accountId)
    }
    composable<LoanScheduleRoute> { entry -> LoanScheduleScreen(navigator, entry.toRoute<LoanScheduleRoute>().accountId) }
}
