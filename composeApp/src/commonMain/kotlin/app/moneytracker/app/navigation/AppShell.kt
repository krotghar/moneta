package app.moneytracker.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.moneytracker.core.designsystem.component.MtFab
import app.moneytracker.core.designsystem.component.MtNavigationBar
import app.moneytracker.core.designsystem.component.NavItem
import app.moneytracker.core.navigation.AccountsRoute
import app.moneytracker.core.navigation.BudgetRoute
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.core.navigation.OperationsRoute
import app.moneytracker.core.navigation.Route
import app.moneytracker.core.navigation.SettingsRoute
import kotlin.reflect.KClass

private class Tab(val item: NavItem, val route: Route, val routeClass: KClass<out Route>)

private val tabs = listOf(
    Tab(NavItem("Операции", "receipt_long"), OperationsRoute, OperationsRoute::class),
    Tab(NavItem("Счета", "account_balance_wallet"), AccountsRoute, AccountsRoute::class),
    Tab(NavItem("Бюджет", "donut_large"), BudgetRoute(), BudgetRoute::class),
    Tab(NavItem("Ещё", "menu"), SettingsRoute, SettingsRoute::class),
)

private val fabRoutes = listOf(OperationsRoute::class, AccountsRoute::class)

/** Bottom navigation of the four sections and the «new operation» FAB; both are shown only on those sections. */
@Composable
internal fun AppShell() {
    val navController = rememberNavController()
    val navigator = remember(navController) { NavControllerNavigator(navController) }
    val destination = navController.currentBackStackEntryAsState().value?.destination
    val selectedIndex = destination?.let { current ->
        tabs.indexOfFirst { tab -> current.hierarchy.any { it.hasRoute(tab.routeClass) } }
    } ?: -1
    val showFab = destination?.let { current -> fabRoutes.any { route -> current.hierarchy.any { it.hasRoute(route) } } } == true

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            AppNavHost(navController, navigator)
            if (showFab) {
                MtFab(
                    onClick = { navController.navigate(OperationEditorRoute()) },
                    contentDescription = "Новая операция",
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                )
            }
        }
        if (selectedIndex >= 0) {
            MtNavigationBar(
                items = tabs.map { it.item },
                selectedIndex = selectedIndex,
                onSelect = { navController.switchTab(tabs[it].route) },
            )
        }
    }
}

private fun NavHostController.switchTab(route: Route) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
