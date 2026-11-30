package app.moneytracker.feature.accounts.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.AccountEditorRoute
import app.moneytracker.core.navigation.AccountsRoute
import app.moneytracker.feature.accounts.stub.AccountsStubScreen

fun NavGraphBuilder.accountsGraph(navigator: Navigator) {
    composable<AccountsRoute> {
        AccountsStubScreen(
            title = "Счета",
            details = "AccountsRoute",
            actions = listOf(
                "Новый счёт" to { navigator.navigateTo(AccountEditorRoute()) },
                "Редактировать счёт (заглушка)" to { navigator.navigateTo(AccountEditorRoute("stub-account")) },
            ),
            onBack = navigator::navigateBack,
        )
    }
    composable<AccountEditorRoute> { entry ->
        val route = entry.toRoute<AccountEditorRoute>()
        AccountsStubScreen(
            title = "Редактор счёта",
            details = "accountId = ${route.accountId}",
            actions = emptyList(),
            onBack = navigator::navigateBack,
        )
    }
}
