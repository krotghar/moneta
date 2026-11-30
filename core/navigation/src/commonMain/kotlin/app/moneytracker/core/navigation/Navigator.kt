package app.moneytracker.core.navigation

interface Navigator {
    fun navigateTo(route: Route)
    fun navigateBack()
}
