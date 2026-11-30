package app.moneytracker.app.navigation

import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.Route

internal class NavControllerNavigator(
    private val navController: NavHostController,
) : Navigator {
    override fun navigateTo(route: Route) {
        navController.navigate(route)
    }

    /**
     * Pops one screen. Ignored while the current screen is already leaving (a double tap on «назад» would pop
     * the screen below it) and when only the start destination is left.
     */
    override fun navigateBack() {
        val current = navController.currentBackStackEntry ?: return
        if (current.lifecycle.currentState != Lifecycle.State.RESUMED) return
        if (navController.previousBackStackEntry == null) return
        navController.popBackStack()
    }
}
