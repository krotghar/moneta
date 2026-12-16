package app.moneta.feature.analytics.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.core.navigation.Route
import app.moneta.feature.analytics.navigation.AnalyticsScreen
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.isAnalyticsReport

/** True inside the report column of a wide window: the period is chosen over the summary, not in the report. */
internal val LocalInReportPane = staticCompositionLocalOf { false }

/**
 * The reports shown at the right of the summary on a wide window: the one opened from the summary first, the ones
 * opened from it deeper on top. Kept by the summary screen, so leaving the tab and coming back keeps them.
 */
internal class ReportPaneModel(initial: Route) : ViewModel() {
    val stack = mutableStateListOf(initial)

    /** A report opened from the summary replaces the whole column. */
    fun show(route: Route) {
        if (stack.size == 1 && stack[0] == route) return
        stack.clear()
        stack.add(route)
    }

    fun push(route: Route) {
        if (stack.last() != route) stack.add(route)
    }

    fun pop(): Route? = if (stack.size > 1) stack.removeAt(stack.lastIndex) else null
}

internal val DefaultPaneReport: Route = AnalyticsPaceRoute()

/**
 * The report column: the top of [model]'s stack, «назад» in its header and the system back while there is a report
 * under it. Reports open in the column, other screens (operation entry, import) — through [nav].
 */
@Composable
internal fun ReportPane(model: ReportPaneModel, nav: ReportNav) {
    val stack = model.stack
    val depth = stack.size
    val current = stack.last()
    val saved = rememberSaveableStateHolder()
    val back = {
        val key = paneKey(model.stack.size, model.stack.last())
        if (model.pop() != null) saved.removeState(key)
    }
    val paneNav = ReportNav(
        back = if (depth > 1) back else null,
        open = { route -> if (route.isAnalyticsReport()) model.push(route) else nav.open(route) },
    )
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = depth > 1,
        onBackCompleted = back,
    )
    CompositionLocalProvider(LocalInReportPane provides true) {
        saved.SaveableStateProvider(paneKey(depth, current)) { AnalyticsScreen(current, paneNav) }
    }
}

private fun paneKey(depth: Int, route: Route): String = "$depth:$route"
