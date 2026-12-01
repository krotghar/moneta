package app.moneytracker.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.rememberNavController
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneytracker.core.designsystem.component.MtFab
import app.moneytracker.core.designsystem.component.MtNavigationBar
import app.moneytracker.core.designsystem.component.NavItem
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.navigation.AccountsRoute
import app.moneytracker.core.navigation.BudgetRoute
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.core.navigation.OperationsRoute
import app.moneytracker.core.navigation.Route
import app.moneytracker.core.navigation.SettingsRoute

private class Tab(val item: NavItem, val route: Route)

private val tabs = listOf(
    Tab(NavItem("Операции", "receipt_long"), OperationsRoute),
    Tab(NavItem("Счета", "account_balance_wallet"), AccountsRoute),
    Tab(NavItem("Бюджет", "donut_large"), BudgetRoute()),
    Tab(NavItem("Ещё", "menu"), SettingsRoute),
)

private val fabRoutes = listOf(OperationsRoute::class, AccountsRoute::class)

/**
 * Bottom navigation of the four sections, each with its own back stack, and the «new operation» FAB on the
 * «Операции» and «Счета» roots.
 */
@Composable
internal fun AppShell() {
    val controllers = tabs.map { rememberNavController() }
    val selected = rememberSaveable { mutableIntStateOf(FIRST_TAB) }
    val stacks = remember(controllers) { TabStacks(controllers, selected) }
    val navigators = remember(controllers) { controllers.map(::NavControllerNavigator) }
    val navigator = navigators[stacks.selected]
    val screens = stacks.current.currentBackStack.collectAsState().value.screens
    val destination = screens.lastOrNull()?.destination
    val showFab = destination?.let { current -> fabRoutes.any { route -> current.hierarchy.any { it.hasRoute(route) } } } == true
    val tabStates = rememberSaveableStateHolder()

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = stacks.backLeavesTab(screens),
        onBackCompleted = stacks::onBackAtTabRoot,
    )
    Scaffold(
        bottomBar = {
            if (screens.showsNavigationBar()) {
                MtNavigationBar(
                    items = tabs.map { it.item },
                    selectedIndex = stacks.selected,
                    onSelect = stacks::onTabTap,
                )
            }
        },
        floatingActionButton = {
            if (showFab) {
                MtFab(
                    onClick = { navigator.navigateTo(OperationEditorRoute()) },
                    contentDescription = "Новая операция",
                )
            }
        },
        containerColor = MoneyTrackerTheme.colors.surface,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).windowInsetsPadding(WindowInsets.safeDrawing)) {
            tabStates.SaveableStateProvider(stacks.selected) {
                AppNavHost(stacks.current, navigator, startDestination = tabs[stacks.selected].route)
            }
        }
    }
}
