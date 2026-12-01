package app.moneytracker.app.navigation

import app.moneytracker.core.navigation.Route

/**
 * Drops a repeated [Route] navigation while the screen that the previous one opened is still on top: a double
 * tap on a row or on the FAB would otherwise open the screen twice. [remember] takes the id of the entry the
 * navigation opened; once the user comes back, the entry on top is another one and the route is allowed again.
 */
internal class RepeatNavigationGuard {
    private var lastRoute: Route? = null
    private var openedEntryId: String? = null

    fun allows(route: Route, topEntryId: String?): Boolean =
        !(route == lastRoute && topEntryId != null && topEntryId == openedEntryId)

    fun remember(route: Route, openedEntryId: String?) {
        lastRoute = route
        this.openedEntryId = openedEntryId
    }
}
