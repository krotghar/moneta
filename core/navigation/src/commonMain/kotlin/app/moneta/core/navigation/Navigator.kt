package app.moneta.core.navigation

interface Navigator {
    fun navigateTo(route: Route)
    fun navigateBack()
}
