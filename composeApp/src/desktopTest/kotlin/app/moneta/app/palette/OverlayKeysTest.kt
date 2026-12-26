package app.moneta.app.palette

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.input.key.Key
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import app.moneta.app.navigation.FIRST_TAB
import app.moneta.app.navigation.TabStacks
import app.moneta.app.navigation.screens
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.navigation.AccountEditorRoute
import app.moneta.core.navigation.AccountsRoute
import app.moneta.core.navigation.OperationsRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class OverlayKeysTest {

    // NavBackStackEntry checks for the main thread, which on the JVM is whatever `Dispatchers.Main` says.
    init {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    private val destinations: NavGraphBuilder.() -> Unit = {
        composable<OperationsRoute> {}
        composable<AccountsRoute> {}
        composable<AccountEditorRoute> {}
    }
    private val operationsTab = NavHostController().apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        graph = createGraph(startDestination = OperationsRoute, builder = destinations)
    }
    private val accountsTab = NavHostController().apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        graph = createGraph(startDestination = AccountsRoute, builder = destinations)
    }
    private val accountsIndex = 1
    private val stacks = TabStacks(listOf(operationsTab, accountsTab), mutableIntStateOf(FIRST_TAB))

    private val commandK = MtShortcut(Key.K, command = true)
    private val slashQuestion = MtShortcut(Key.Slash, shift = true)
    private val sevenQuestion = MtShortcut(Key.Seven, shift = true)

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `WHEN command K is pressed EXPECT the quick jump`() {
        // Prepare
        val expected = ShellOverlay.Palette

        // Do
        val actual = overlayKey(commandK, panel = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a question mark is pressed in either layout EXPECT the list of keys`() {
        // Prepare
        val expected = listOf<ShellOverlay?>(ShellOverlay.Help, ShellOverlay.Help)

        // Do
        val actual = listOf(slashQuestion, sevenQuestion).map { overlayKey(it, panel = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no side panel EXPECT both are silent`() {
        // Prepare
        val expected = List<ShellOverlay?>(3) { null }

        // Do
        val actual = listOf(commandK, slashQuestion, sevenQuestion).map { overlayKey(it, panel = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN other keys are pressed EXPECT nothing`() {
        // Prepare
        val shortcuts = listOf(
            MtShortcut(Key.K),
            MtShortcut(Key.K, shift = true),
            MtShortcut(Key.K, command = true, shift = true),
            MtShortcut(Key.Slash),
            MtShortcut(Key.Seven),
            MtShortcut(Key.Slash, command = true, shift = true),
            MtShortcut(Key.N),
        )
        val expected = List<ShellOverlay?>(shortcuts.size) { null }

        // Do
        val actual = shortcuts.map { overlayKey(it, panel = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the root of another section is shown EXPECT it is selected with nothing above`() {
        // Prepare
        accountsTab.navigate(AccountEditorRoute("acc"))
        val expected = accountsIndex to 1

        // Do
        stacks.showRoot(accountsIndex)
        val actual = stacks.selected to accountsTab.currentBackStack.value.screens.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the root of the shown section is shown EXPECT nothing above it`() {
        // Prepare
        stacks.onTabTap(accountsIndex)
        accountsTab.navigate(AccountEditorRoute("acc"))
        val expected = accountsIndex to 1

        // Do
        stacks.showRoot(accountsIndex)
        val actual = stacks.selected to accountsTab.currentBackStack.value.screens.size

        // Check
        assertEquals(expected, actual)
    }
}
