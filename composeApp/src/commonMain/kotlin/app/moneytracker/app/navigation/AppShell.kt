package app.moneytracker.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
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
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.navigation.AccountsRoute
import app.moneytracker.core.navigation.AnalyticsRoute
import app.moneytracker.core.navigation.BudgetRoute
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.core.navigation.OperationsRoute
import app.moneytracker.core.navigation.Route
import app.moneytracker.core.navigation.SettingsRoute
import app.moneytracker.feature.operations.deletion.OperationDeletion
import org.koin.compose.koinInject

/**
 * Lives as long as the app screen, not through a rotation: when it is cleared (the activity is finishing, the window
 * is closed) the snackbar «Вернуть» is gone for good, so the pending deletion is settled and does not pop up later.
 */
private class DeletionExitGuard(private val deletion: OperationDeletion) : ViewModel() {
    override fun onCleared() {
        deletion.pending.value?.let(deletion::settle)
    }
}

private class Tab(val item: NavItem, val route: Route)

private val tabs = listOf(
    Tab(NavItem("Операции", "receipt_long"), OperationsRoute),
    Tab(NavItem("Счета", "account_balance_wallet"), AccountsRoute),
    Tab(NavItem("Бюджет", "donut_large"), BudgetRoute()),
    Tab(NavItem("Аналитика", "bar_chart"), AnalyticsRoute),
    Tab(NavItem("Ещё", "menu"), SettingsRoute),
)

private val fabRoutes = listOf(OperationsRoute::class)

/**
 * Bottom navigation of the five sections, each with its own back stack, the «new operation» FAB on the
 * «Операции» root and the «Операция удалена» snackbar with «Вернуть» above the content.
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
    val deletion = koinInject<OperationDeletion>()
    viewModel<DeletionExitGuard>(factory = viewModelFactory { initializer { DeletionExitGuard(deletion) } })
    val pending by deletion.pending.collectAsState()
    val deletionSnackbar = remember { SnackbarHostState() }
    LaunchedEffect(pending) {
        val id = pending ?: return@LaunchedEffect
        val result = deletionSnackbar.showSnackbar("Операция удалена", actionLabel = "Вернуть", duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) deletion.undo(id) else deletion.settle(id)
    }
    LaunchedEffect(deletion) { deletion.messages.collect { deletionSnackbar.showSnackbar(it) } }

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
        containerColor = MoneyTrackerTheme.colors.surface,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding).windowInsetsPadding(WindowInsets.safeDrawing)) {
            tabStates.SaveableStateProvider(stacks.selected) {
                AppNavHost(stacks.current, navigator, startDestination = tabs[stacks.selected].route)
            }
            // The FAB stands above the snackbar, as on the canvas (the M3 Scaffold slots put the snackbar above the FAB).
            Column(Modifier.align(Alignment.BottomEnd).fillMaxWidth(), horizontalAlignment = Alignment.End) {
                if (showFab) {
                    MtFab(
                        onClick = { navigator.navigateTo(OperationEditorRoute()) },
                        contentDescription = "Новая операция",
                        modifier = Modifier.padding(end = 16.dp, bottom = 16.dp),
                    )
                }
                SnackbarHost(deletionSnackbar) {
                    Snackbar(
                        it,
                        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
                        shape = MtShapes.xs,
                        containerColor = MoneyTrackerTheme.colors.inverseSurface,
                        contentColor = MoneyTrackerTheme.colors.inverseOnSurface,
                        actionColor = MoneyTrackerTheme.colors.inversePrimary,
                    )
                }
            }
        }
    }
}
