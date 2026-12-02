package app.moneta.feature.accounts.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.navigation.AccountEditorRoute
import app.moneta.core.navigation.AccountsRoute
import app.moneta.core.navigation.Navigator
import app.moneta.feature.accounts.card.AccountCardScreen
import app.moneta.feature.accounts.editor.AccountFormScreen
import app.moneta.feature.accounts.list.AccountsScreen

fun NavGraphBuilder.accountsGraph(navigator: Navigator) {
    composable<AccountsRoute> { AccountsScreen(navigator) }
    composable<AccountEditorRoute> { entry ->
        val accountId = entry.toRoute<AccountEditorRoute>().accountId
        if (accountId == null) AccountFormScreen(navigator) else AccountCardScreen(navigator, accountId)
    }
}
