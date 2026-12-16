package app.moneta.feature.analytics.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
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
 * One report in the column with its own view models, as a nav entry has on a narrow window: a report opened again
 * starts afresh, the one under it keeps its state.
 */
internal class PaneLevel(val id: Int, val route: Route) : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

/**
 * The reports shown at the right of the summary on a wide window: the one opened from the summary first, the ones
 * opened from it deeper on top. Kept by the summary screen, so leaving the tab and coming back keeps them.
 */
internal class ReportPaneModel(initial: Route) : ViewModel() {
    private var nextId = 0
    private val created = mutableListOf<PaneLevel>()
    val stack = mutableStateListOf(level(initial))

    /** A report opened from the summary replaces the column; the one already open there goes back to its first screen. */
    fun show(route: Route) {
        if (stack[0].route == route) {
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
        } else {
            stack.clear()
            stack.add(level(route))
        }
    }

    fun push(route: Route) {
        if (stack.last().route != route) stack.add(level(route))
    }

    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /**
     * Clears the levels no longer in the stack and returns their ids; called after they have left the composition,
     * not while it still reads their models.
     */
    fun releaseGone(): List<Int> {
        val gone = created.filter { it !in stack }
        created.removeAll(gone)
        gone.forEach { it.viewModelStore.clear() }
        return gone.map { it.id }
    }

    override fun onCleared() = created.forEach { it.viewModelStore.clear() }

    private fun level(route: Route) = PaneLevel(nextId++, route).also { created += it }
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
    LaunchedEffect(stack.toList()) { model.releaseGone().forEach(saved::removeState) }
    val paneNav = ReportNav(
        back = if (depth > 1) model::pop else null,
        open = { route -> if (route.isAnalyticsReport()) model.push(route) else nav.open(route) },
    )
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = depth > 1,
        onBackCompleted = model::pop,
    )
    CompositionLocalProvider(LocalInReportPane provides true, LocalViewModelStoreOwner provides current) {
        saved.SaveableStateProvider(current.id) { AnalyticsScreen(current.route, paneNav) }
    }
}
