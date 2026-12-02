package app.moneytracker.app.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import app.moneytracker.app.home.HomeScreen
import app.moneytracker.core.navigation.HomeRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.Route
import app.moneytracker.feature.accounts.navigation.accountsGraph
import app.moneytracker.feature.analytics.navigation.analyticsGraph
import app.moneytracker.feature.backup.navigation.backupGraph
import app.moneytracker.feature.budget.navigation.budgetGraph
import app.moneytracker.feature.categories.navigation.categoriesGraph
import app.moneytracker.feature.currency.navigation.currencyGraph
import app.moneytracker.feature.imports.navigation.importGraph
import app.moneytracker.feature.operations.navigation.operationsGraph

@Composable
internal fun AppNavHost(navController: NavHostController, navigator: Navigator, startDestination: Route) {
    NavHost(navController = navController, startDestination = startDestination) {
        composable<HomeRoute> { HomeScreen(navigator) }
        operationsGraph(navigator)
        accountsGraph(navigator)
        categoriesGraph(navigator)
        currencyGraph(navigator)
        budgetGraph(navigator)
        analyticsGraph(navigator)
        importGraph(navigator)
        backupGraph(navigator)
    }
}
