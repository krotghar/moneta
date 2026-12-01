package app.moneytracker.app.navigation

import androidx.navigation.NavHostController
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.Route

internal class NavControllerNavigator(
    private val navController: NavHostController,
) : Navigator {
    private val repeatGuard = RepeatNavigationGuard()

    /** A repeat of the same route while the screen it opened is still on top (a double tap) is ignored. */
    override fun navigateTo(route: Route) {
        if (!repeatGuard.allows(route, navController.currentBackStackEntry?.id)) return
        navController.navigate(route)
        repeatGuard.remember(route, navController.currentBackStackEntry?.id)
    }

    /**
     * Pops one screen. Ignored while a pop transition is running (a double tap on «назад» would pop the screen
     * below it) and when only the start destination is left. The state of the current entry does not matter:
     * it may be STARTED for a while without focus or during the enter animation, and the close must not be lost.
     */
    override fun navigateBack() {
        val popping = navController.visibleEntries.value.any { it !in navController.currentBackStack.value }
        if (popping) return
        if (navController.previousBackStackEntry == null) return
        navController.popBackStack()
    }
}
