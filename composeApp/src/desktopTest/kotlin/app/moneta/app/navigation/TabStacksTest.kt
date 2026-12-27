package app.moneta.app.navigation

import app.moneta.core.navigation.LoanScheduleRoute
import app.moneta.core.navigation.DebtEntryRoute
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import app.moneta.core.navigation.AccountEditorRoute
import app.moneta.core.navigation.AccountsRoute
import app.moneta.core.navigation.CategoriesRoute
import app.moneta.core.navigation.CurrencyCalculatorRoute
import app.moneta.core.navigation.ImportRoute
import app.moneta.core.navigation.ReconcileRoute
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.OperationsRoute
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.core.navigation.RecurringRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TabStacksTest {

    // NavBackStackEntry checks for the main thread, which on the JVM is whatever `Dispatchers.Main` says.
    init {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    private val destinations: NavGraphBuilder.() -> Unit = {
        composable<OperationsRoute> {}
        composable<OperationEditorRoute> {}
        composable<AccountsRoute> {}
        composable<AccountEditorRoute> {}
        composable<ImportRoute> {}
        composable<ReconcileRoute> {}
        composable<CurrencyCalculatorRoute> {}
        composable<DebtEntryRoute> {}
        composable<LoanScheduleRoute> {}
        composable<CategoriesRoute> {}
        composable<RecurringRoute> {}
        composable<RecurringFormRoute> {}
    }
    private val operationsTab = NavHostController().apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        graph = createGraph(startDestination = OperationsRoute, builder = destinations)
    }
    private val accountsTab = NavHostController().apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        graph = createGraph(startDestination = AccountsRoute, builder = destinations)
    }
    private val restoredTab = NavHostController().apply { navigatorProvider.addNavigator(ComposeNavigator()) }
    private val viewModelStore = ViewModelStore()
    private val accountsIndex = 1
    private val selected = mutableIntStateOf(FIRST_TAB)
    private val stacks = TabStacks(listOf(operationsTab, accountsTab), selected)

    private val NavHostController.routes: List<String?>
        get() = currentBackStack.value.screens.map { it.destination.route }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `WHEN another tab is tapped EXPECT it is shown`() {
        // Prepare

        // Do
        stacks.onTabTap(accountsIndex)

        // Check
        val actual = stacks.selected
        assertEquals(accountsIndex, actual)
    }

    @Test
    fun `WHEN another tab is tapped EXPECT the left tab keeps its stack`() {
        // Prepare
        operationsTab.navigate(OperationEditorRoute("op"))
        val expected = operationsTab.routes

        // Do
        stacks.onTabTap(accountsIndex)

        // Check
        val actual = operationsTab.routes
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN coming back to a tab EXPECT its stack is as it was left`() {
        // Prepare
        stacks.onTabTap(accountsIndex)
        accountsTab.navigate(AccountEditorRoute("acc"))
        val expected = accountsTab.currentBackStackEntry?.id
        stacks.onTabTap(FIRST_TAB)

        // Do
        stacks.onTabTap(accountsIndex)

        // Check
        val actual = stacks.current.currentBackStackEntry?.id
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the shown tab is tapped EXPECT its stack returns to the same root entry`() {
        // Prepare
        stacks.onTabTap(accountsIndex)
        val expected = listOf(accountsTab.currentBackStackEntry?.id)
        accountsTab.navigate(AccountEditorRoute("acc"))
        accountsTab.navigate(OperationEditorRoute("op"))

        // Do
        stacks.onTabTap(accountsIndex)

        // Check
        val actual = accountsTab.currentBackStack.value.screens.map { it.id }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the shown tab is tapped EXPECT other tabs keep their stacks`() {
        // Prepare
        operationsTab.navigate(OperationEditorRoute("op"))
        val expected = operationsTab.routes
        stacks.onTabTap(accountsIndex)
        accountsTab.navigate(AccountEditorRoute("acc"))

        // Do
        stacks.onTabTap(accountsIndex)

        // Check
        val actual = operationsTab.routes
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN on the root of the first tab EXPECT back is left to the app`() {
        // Prepare

        // Do
        val actual = stacks.backLeavesTab(operationsTab.currentBackStack.value.screens)

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN on a nested screen of another tab EXPECT back stays in the tab`() {
        // Prepare
        stacks.onTabTap(accountsIndex)
        accountsTab.navigate(AccountEditorRoute("acc"))

        // Do
        val actual = stacks.backLeavesTab(accountsTab.currentBackStack.value.screens)

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN on the root of another tab EXPECT back leaves the tab`() {
        // Prepare
        stacks.onTabTap(accountsIndex)

        // Do
        val actual = stacks.backLeavesTab(accountsTab.currentBackStack.value.screens)

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN back leaves a tab EXPECT the first tab is shown`() {
        // Prepare
        stacks.onTabTap(accountsIndex)

        // Do
        stacks.onBackAtTabRoot()

        // Check
        val actual = stacks.selected
        assertEquals(FIRST_TAB, actual)
    }

    @Test
    fun `WHEN back leaves a tab EXPECT the first tab keeps its stack`() {
        // Prepare
        operationsTab.navigate(OperationEditorRoute("op"))
        val expected = operationsTab.routes
        stacks.onTabTap(accountsIndex)

        // Do
        stacks.onBackAtTabRoot()

        // Check
        val actual = stacks.current.routes
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a nested screen of a tab is shown EXPECT the bottom bar is shown`() {
        // Prepare
        accountsTab.navigate(AccountEditorRoute("acc"))

        // Do
        val actual = accountsTab.currentBackStack.value.showsNavigationBar()

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN operation entry is shown EXPECT the bottom bar is hidden`() {
        // Prepare
        operationsTab.navigate(OperationEditorRoute())

        // Do
        val actual = operationsTab.currentBackStack.value.showsNavigationBar()

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN import is shown EXPECT the bottom bar is hidden`() {
        // Prepare
        operationsTab.navigate(ImportRoute)

        // Do
        val actual = operationsTab.currentBackStack.value.showsNavigationBar()

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN reconciliation is shown EXPECT the bottom bar is hidden`() {
        // Prepare
        operationsTab.navigate(ReconcileRoute())

        // Do
        val actual = operationsTab.currentBackStack.value.showsNavigationBar()

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN currency calculator is shown EXPECT the bottom bar is hidden`() {
        // Prepare
        operationsTab.navigate(CurrencyCalculatorRoute)

        // Do
        val actual = operationsTab.currentBackStack.value.showsNavigationBar()

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN recurring list is shown EXPECT the bottom bar is shown`() {
        // Prepare
        operationsTab.navigate(RecurringRoute)

        // Do
        val actual = operationsTab.currentBackStack.value.showsNavigationBar()

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN recurring form is on the stack EXPECT navigation bar hidden`() {
        // Prepare
        operationsTab.navigate(RecurringRoute)
        operationsTab.navigate(RecurringFormRoute())

        // Do
        val actual = operationsTab.currentBackStack.value.showsNavigationBar()

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN a screen is opened from operation entry EXPECT the bottom bar stays hidden`() {
        // Prepare
        accountsTab.navigate(OperationEditorRoute("op"))
        accountsTab.navigate(CategoriesRoute)

        // Do
        val actual = accountsTab.currentBackStack.value.showsNavigationBar()

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN a restored tab gets its graph before its NavHost EXPECT its saved stack`() {
        // Prepare
        operationsTab.navigate(OperationEditorRoute("op"))
        restoredTab.restoreState(operationsTab.saveState())
        val expected = operationsTab.routes

        // Do
        restoredTab.ensureGraph(viewModelStore, OperationsRoute, destinations)

        // Check
        val actual = restoredTab.routes
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a tab with nothing saved gets its graph EXPECT its start screen`() {
        // Prepare

        // Do
        restoredTab.ensureGraph(viewModelStore, AccountsRoute, destinations)

        // Check
        val expected = accountsTab.routes
        val actual = restoredTab.routes
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the NavHost sets the graph after it was set ahead EXPECT the restored stack is kept`() {
        // Prepare
        operationsTab.navigate(OperationEditorRoute("op"))
        restoredTab.restoreState(operationsTab.saveState())
        restoredTab.ensureGraph(viewModelStore, OperationsRoute, destinations)
        val expected = restoredTab.routes

        // Do
        restoredTab.setViewModelStore(viewModelStore)
        restoredTab.graph = restoredTab.createGraph(startDestination = OperationsRoute, builder = destinations)

        // Check
        val actual = restoredTab.routes
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a tab that has its graph is ensured again EXPECT its stack is left as it is`() {
        // Prepare
        accountsTab.navigate(AccountEditorRoute("acc"))
        val expected = accountsTab.routes

        // Do
        accountsTab.ensureGraph(viewModelStore, OperationsRoute, destinations)

        // Check
        val actual = accountsTab.routes
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the feed is asked from another tab EXPECT it is shown with nothing above it`() {
        // Prepare
        operationsTab.navigate(RecurringRoute)
        stacks.onTabTap(accountsIndex)
        val expected = FIRST_TAB to 1

        // Do
        stacks.showFeed()
        val actual = stacks.selected to operationsTab.routes.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a form with its own unsaved text is shown EXPECT no side panel`() {
        // Prepare
        val routes = listOf(OperationEditorRoute(), DebtEntryRoute(), ImportRoute)
        val expected = List(3) { false }

        // Do
        val shown = routes.map { route ->
            operationsTab.navigate(route)
            operationsTab.currentBackStack.value.showsSidebar().also { operationsTab.popBackStack() }
        }
        val actual = shown

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the calculator, the loan schedule, the reconciliation or the rule form is shown EXPECT the side panel stays`() {
        // Prepare
        val routes = listOf(CurrencyCalculatorRoute, LoanScheduleRoute("acc"), ReconcileRoute(), RecurringFormRoute())
        val expected = List(4) { true }

        // Do
        val shown = routes.map { route ->
            operationsTab.navigate(route)
            operationsTab.currentBackStack.value.showsSidebar().also { operationsTab.popBackStack() }
        }
        val actual = shown

        // Check
        assertEquals(expected, actual)
    }
}
