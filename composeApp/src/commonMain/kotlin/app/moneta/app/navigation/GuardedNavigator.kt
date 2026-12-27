package app.moneta.app.navigation

import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route

/**
 * «Back» asks before closing an editor with something typed; [navigateTo] does not, as the editor stays under the new
 * screen. No editor attaches to [guard] on a narrow window, so there it changes nothing.
 */
internal class GuardedNavigator(private val navigator: Navigator, private val guard: MtLeaveGuard) : Navigator {
    override fun navigateTo(route: Route) = navigator.navigateTo(route)

    override fun navigateBack() = guard.leave(navigator::navigateBack)
}
