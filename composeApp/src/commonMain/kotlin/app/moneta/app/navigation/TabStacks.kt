package app.moneta.app.navigation

import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Stable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavGraph
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.createGraph
import app.moneta.core.navigation.Route
import app.moneta.core.navigation.CurrencyCalculatorRoute
import app.moneta.core.navigation.DebtEntryRoute
import app.moneta.core.navigation.ImportRoute
import app.moneta.core.navigation.LoanScheduleRoute
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.ReconcileRoute
import app.moneta.core.navigation.RecurringFormRoute

internal const val FIRST_TAB = 0

private val barlessRoutes = listOf(
    OperationEditorRoute::class,
    DebtEntryRoute::class,
    ImportRoute::class,
    ReconcileRoute::class,
    CurrencyCalculatorRoute::class,
    RecurringFormRoute::class,
    LoanScheduleRoute::class,
)

/**
 * The bottom bar tabs, each with its own back stack in its own [NavHostController]: switching tabs keeps every
 * stack as it was left.
 */
@Stable
internal class TabStacks(
    private val controllers: List<NavHostController>,
    private val selectedState: MutableIntState,
) {
    val selected: Int get() = selectedState.intValue
    val current: NavHostController get() = controllers[selected]

    fun onTabTap(index: Int) {
        if (index != selected) {
            selectedState.intValue = index
            return
        }
        popToRoot(index)
    }

    /** The feed itself, whatever was open above it: where «Новая операция» and an account of the side panel lead. */
    fun showFeed() {
        selectedState.intValue = FIRST_TAB
        popToRoot(FIRST_TAB)
    }

    private fun popToRoot(index: Int) {
        val controller = controllers[index]
        controller.popBackStack(controller.graph.findStartDestination().id, inclusive = false)
    }

    fun backLeavesTab(screens: List<NavBackStackEntry>): Boolean = selected != FIRST_TAB && screens.size <= 1

    fun onBackAtTabRoot() {
        selectedState.intValue = FIRST_TAB
    }
}

/**
 * Sets the tab's graph, restoring its saved stack, before the tab's NavHost is composed. The NavHost later sets an
 * equal graph, which keeps the stack. A controller that already has its graph is left as it is.
 */
internal fun NavHostController.ensureGraph(
    viewModelStore: ViewModelStore,
    startDestination: Route,
    builder: NavGraphBuilder.() -> Unit,
) {
    if (currentBackStack.value.isNotEmpty()) return
    setViewModelStore(viewModelStore)
    graph = createGraph(startDestination = startDestination, builder = builder)
}

internal val List<NavBackStackEntry>.screens: List<NavBackStackEntry>
    get() = filterNot { it.destination is NavGraph }

/** A screen opened from a full-screen flow (categories from operation entry) belongs to the flow: no bar there either. */
internal fun List<NavBackStackEntry>.showsNavigationBar(): Boolean =
    none { entry -> barlessRoutes.any { entry.destination.hasRoute(it) } }

/** Forms that take the whole window with unsaved text of their own; the calculator and the loan schedule do not. */
private val panellessRoutes = listOf(
    OperationEditorRoute::class,
    DebtEntryRoute::class,
    ImportRoute::class,
    ReconcileRoute::class,
    RecurringFormRoute::class,
)

/** Whether the side panel of a wide window is shown. */
internal fun List<NavBackStackEntry>.showsSidebar(): Boolean =
    none { entry -> panellessRoutes.any { entry.destination.hasRoute(it) } }
