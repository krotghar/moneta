package app.moneytracker.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.moneytracker.app.home.HomeScreen
import app.moneytracker.core.navigation.HomeRoute
import app.moneytracker.feature.accounts.navigation.accountsGraph
import app.moneytracker.feature.backup.navigation.backupGraph
import app.moneytracker.feature.budget.navigation.budgetGraph
import app.moneytracker.feature.categories.navigation.categoriesGraph
import app.moneytracker.feature.currency.navigation.currencyGraph
import app.moneytracker.feature.imports.navigation.importGraph
import app.moneytracker.feature.operations.navigation.operationsGraph

@Composable
internal fun AppNavHost() {
    val navController = rememberNavController()
    val navigator = remember(navController) { NavControllerNavigator(navController) }
    NavHost(navController = navController, startDestination = HomeRoute) {
        composable<HomeRoute> { HomeScreen(navigator) }
        operationsGraph(navigator)
        accountsGraph(navigator)
        categoriesGraph(navigator)
        currencyGraph(navigator)
        budgetGraph(navigator)
        importGraph(navigator)
        backupGraph(navigator)
    }
}
