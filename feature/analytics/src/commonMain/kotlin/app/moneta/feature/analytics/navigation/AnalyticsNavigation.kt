package app.moneta.feature.analytics.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.navigation.AnalyticsAgeOfMoneyRoute
import app.moneta.core.navigation.AnalyticsRoute
import app.moneta.core.navigation.AnalyticsCalendarRoute
import app.moneta.core.navigation.AnalyticsCapitalRoute
import app.moneta.core.navigation.AnalyticsCategoriesRoute
import app.moneta.core.navigation.AnalyticsCategoryRoute
import app.moneta.core.navigation.AnalyticsCompareRoute
import app.moneta.core.navigation.AnalyticsIncomeExpenseRoute
import app.moneta.core.navigation.AnalyticsOpsRoute
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.core.navigation.AnalyticsPayeesRoute
import app.moneta.core.navigation.AnalyticsPlanFactRoute
import app.moneta.core.navigation.AnalyticsRecurringRoute
import app.moneta.core.navigation.AnalyticsReserveRoute
import app.moneta.core.navigation.AnalyticsReviewRoute
import app.moneta.core.navigation.AnalyticsTopRoute
import app.moneta.core.navigation.AnalyticsTrendsRoute
import app.moneta.core.navigation.AnalyticsWhyRoute
import app.moneta.core.navigation.Navigator
import app.moneta.core.navigation.Route
import app.moneta.feature.analytics.state.AnalyticsSession
import app.moneta.feature.analytics.state.ReportViewModel
import app.moneta.feature.analytics.ui.AgeOfMoneyScreen
import app.moneta.feature.analytics.ui.CalendarScreen
import app.moneta.feature.analytics.ui.CapitalScreen
import app.moneta.feature.analytics.ui.CategoriesScreen
import app.moneta.feature.analytics.ui.CategoryScreen
import app.moneta.feature.analytics.ui.CompareScreen
import app.moneta.feature.analytics.ui.IncomeExpenseScreen
import app.moneta.feature.analytics.ui.OpsScreen
import app.moneta.feature.analytics.ui.PaceScreen
import app.moneta.feature.analytics.ui.PayeesScreen
import app.moneta.feature.analytics.ui.PlanFactScreen
import app.moneta.feature.analytics.ui.RecurringScreen
import app.moneta.feature.analytics.ui.ReserveScreen
import app.moneta.feature.analytics.ui.ReviewScreen
import app.moneta.feature.analytics.ui.SummaryScreen
import app.moneta.feature.analytics.ui.TopScreen
import app.moneta.feature.analytics.ui.TrendsScreen
import app.moneta.feature.analytics.ui.WhyScreen
import app.moneta.feature.analytics.ui.wide.WideAnalytics
import app.moneta.feature.analytics.ui.wide.wideTarget
import org.koin.compose.koinInject

/** The form of the operation with this id, for a card; the last argument closes it. */
typealias OperationForm = @Composable (operationId: String, onClose: () -> Unit) -> Unit

/**
 * What a report screen may do outside itself; [back] is null where the screen has nowhere to go back to. Without
 * [operationForm] an operation of the wide layout opens as a screen.
 */
internal class ReportNav(val back: (() -> Unit)?, val operationForm: OperationForm? = null, val open: (Route) -> Unit)

fun NavGraphBuilder.analyticsGraph(navigator: Navigator, operationForm: OperationForm? = null) {
    val nav = ReportNav(back = navigator::navigateBack, operationForm = operationForm, open = navigator::navigateTo)
    composable<AnalyticsRoute> { AnalyticsScreen(AnalyticsRoute, nav) }
    composable<AnalyticsReviewRoute> { AnalyticsScreen(it.toRoute<AnalyticsReviewRoute>(), nav) }
    composable<AnalyticsPaceRoute> { AnalyticsScreen(it.toRoute<AnalyticsPaceRoute>(), nav) }
    composable<AnalyticsTrendsRoute> { AnalyticsScreen(AnalyticsTrendsRoute, nav) }
    composable<AnalyticsCategoriesRoute> { AnalyticsScreen(AnalyticsCategoriesRoute, nav) }
    composable<AnalyticsCategoryRoute> { AnalyticsScreen(it.toRoute<AnalyticsCategoryRoute>(), nav) }
    composable<AnalyticsWhyRoute> { AnalyticsScreen(it.toRoute<AnalyticsWhyRoute>(), nav) }
    composable<AnalyticsOpsRoute> { AnalyticsScreen(it.toRoute<AnalyticsOpsRoute>(), nav) }
    composable<AnalyticsCompareRoute> { AnalyticsScreen(AnalyticsCompareRoute, nav) }
    composable<AnalyticsIncomeExpenseRoute> { AnalyticsScreen(AnalyticsIncomeExpenseRoute, nav) }
    composable<AnalyticsCapitalRoute> { AnalyticsScreen(AnalyticsCapitalRoute, nav) }
    composable<AnalyticsPlanFactRoute> { AnalyticsScreen(AnalyticsPlanFactRoute, nav) }
    composable<AnalyticsReserveRoute> { AnalyticsScreen(AnalyticsReserveRoute, nav) }
    composable<AnalyticsAgeOfMoneyRoute> { AnalyticsScreen(AnalyticsAgeOfMoneyRoute, nav) }
    composable<AnalyticsTopRoute> { AnalyticsScreen(AnalyticsTopRoute, nav) }
    composable<AnalyticsPayeesRoute> { AnalyticsScreen(AnalyticsPayeesRoute, nav) }
    composable<AnalyticsCalendarRoute> { AnalyticsScreen(AnalyticsCalendarRoute, nav) }
    composable<AnalyticsRecurringRoute> { AnalyticsScreen(AnalyticsRecurringRoute, nav) }
}

/** The screen of [route], on a wide window — the same report of [WideAnalytics]; shared by the nav graph and the desktop preview. */
@Composable
internal fun AnalyticsScreen(route: Route, nav: ReportNav) {
    if (isWideLayout()) {
        val target = remember(route) { wideTarget(route) }
        WideAnalytics(nav, target.report, target.card)
        return
    }
    val screen = screenOf(route) ?: error("Not an analytics route: $route")
    screen(nav)
}

private fun screenOf(route: Route): (@Composable (ReportNav) -> Unit)? = when (route) {
    AnalyticsRoute -> { nav -> SummaryScreen(nav) }
    is AnalyticsReviewRoute -> { nav -> ReviewScreen(route, nav) }
    is AnalyticsPaceRoute -> { nav -> PaceScreen(route, nav) }
    AnalyticsTrendsRoute -> { nav -> TrendsScreen(nav) }
    AnalyticsCategoriesRoute -> { nav -> CategoriesScreen(nav) }
    is AnalyticsCategoryRoute -> { nav -> CategoryScreen(route, nav) }
    is AnalyticsWhyRoute -> { nav -> WhyScreen(route, nav) }
    is AnalyticsOpsRoute -> { nav -> OpsScreen(route, nav) }
    AnalyticsCompareRoute -> { nav -> CompareScreen(nav) }
    AnalyticsIncomeExpenseRoute -> { nav -> IncomeExpenseScreen(nav) }
    AnalyticsCapitalRoute -> { nav -> CapitalScreen(nav) }
    AnalyticsPlanFactRoute -> { nav -> PlanFactScreen(nav) }
    AnalyticsReserveRoute -> { nav -> ReserveScreen(nav) }
    AnalyticsAgeOfMoneyRoute -> { nav -> AgeOfMoneyScreen(nav) }
    AnalyticsTopRoute -> { nav -> TopScreen(nav) }
    AnalyticsPayeesRoute -> { nav -> PayeesScreen(nav) }
    AnalyticsCalendarRoute -> { nav -> CalendarScreen(nav) }
    AnalyticsRecurringRoute -> { nav -> RecurringScreen(nav) }
    else -> null
}

/**
 * The model of a report screen, kept by the current `ViewModelStoreOwner` (the nav entry) under [key] — the key must
 * carry the route arguments, the preview shares one owner between screens.
 */
@Composable
internal fun <P, T> reportViewModel(
    key: String,
    initialParams: P,
    compute: (book: AnalyticsBook, period: AnalyticsPeriod, params: P) -> T,
): ReportViewModel<P, T> {
    val session = koinInject<AnalyticsSession>()
    return viewModel(key = key) { ReportViewModel(session, initialParams, compute = compute) }
}
