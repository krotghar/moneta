package app.moneytracker.feature.accounts.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.navigation.AccountEditorRoute
import app.moneytracker.core.navigation.AccountsRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.feature.accounts.card.AccountCardScreen
import app.moneytracker.feature.accounts.editor.AccountFormScreen
import app.moneytracker.feature.accounts.list.AccountsScreen

fun NavGraphBuilder.accountsGraph(navigator: Navigator) {
    composable<AccountsRoute> { AccountsScreen(navigator) }
    composable<AccountEditorRoute> { entry ->
        val accountId = entry.toRoute<AccountEditorRoute>().accountId
        if (accountId == null) AccountFormScreen(navigator) else AccountCardScreen(navigator, accountId)
    }
}
