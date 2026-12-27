package app.moneta.app.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import app.moneta.app.home.HomeScreen
import app.moneta.app.more.MoreHost
import app.moneta.app.platformDestinations
import app.moneta.core.model.category.CategoryId
import app.moneta.core.navigation.HomeRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.feature.accounts.navigation.accountsGraph
import app.moneta.feature.analytics.navigation.analyticsGraph
import app.moneta.feature.backup.navigation.backupGraph
import app.moneta.feature.budget.navigation.budgetGraph
import app.moneta.feature.categories.navigation.categoriesGraph
import app.moneta.feature.currency.navigation.currencyGraph
import app.moneta.feature.debts.navigation.debtsGraph
import app.moneta.feature.operations.navigation.operationsGraph
import app.moneta.feature.operations.table.OperationEditorCard
import app.moneta.feature.reconcile.navigation.reconcileGraph
import app.moneta.feature.sync.navigation.syncGraph
import kotlinx.datetime.YearMonth

@Composable
internal fun AppNavHost(
    navController: NavHostController,
    navigator: Navigator,
    startDestination: Route,
    onOpenOperations: (CategoryId, YearMonth) -> Unit,
) {
    NavHost(navController = navController, startDestination = startDestination) { appDestinations(navigator, onOpenOperations) }
}

internal fun NavGraphBuilder.appDestinations(navigator: Navigator, onOpenOperations: (CategoryId, YearMonth) -> Unit) {
    composable<HomeRoute> { HomeScreen(navigator) }
    operationsGraph(navigator)
    accountsGraph(navigator)
    debtsGraph(navigator)
    categoriesGraph(navigator)
    currencyGraph(navigator)
    budgetGraph(navigator, onOpenOperations)
    analyticsGraph(navigator) { operationId, onClose -> OperationEditorCard(navigator, operationId, onClose) }
    reconcileGraph(navigator)
    backupGraph(navigator) { MoreHost(navigator) }
    syncGraph(navigator)
    platformDestinations(navigator)
}
