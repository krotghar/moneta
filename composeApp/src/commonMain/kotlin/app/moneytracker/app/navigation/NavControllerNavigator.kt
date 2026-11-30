package app.moneytracker.app.navigation

import androidx.navigation.NavHostController
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.Route

internal class NavControllerNavigator(
    private val navController: NavHostController,
) : Navigator {
    override fun navigateTo(route: Route) {
        navController.navigate(route)
    }

    override fun navigateBack() {
        navController.popBackStack()
    }
}
