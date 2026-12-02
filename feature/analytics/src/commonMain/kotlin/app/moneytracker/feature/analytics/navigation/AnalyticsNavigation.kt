package app.moneytracker.feature.analytics.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.navigation.AnalyticsRoute
import app.moneytracker.core.navigation.AnalyticsCalendarRoute
import app.moneytracker.core.navigation.AnalyticsCapitalRoute
import app.moneytracker.core.navigation.AnalyticsCategoriesRoute
import app.moneytracker.core.navigation.AnalyticsCategoryRoute
import app.moneytracker.core.navigation.AnalyticsCompareRoute
import app.moneytracker.core.navigation.AnalyticsIncomeExpenseRoute
import app.moneytracker.core.navigation.AnalyticsOpsRoute
import app.moneytracker.core.navigation.AnalyticsPaceRoute
import app.moneytracker.core.navigation.AnalyticsPlanFactRoute
import app.moneytracker.core.navigation.AnalyticsRecurringRoute
import app.moneytracker.core.navigation.AnalyticsReserveRoute
import app.moneytracker.core.navigation.AnalyticsTopRoute
import app.moneytracker.core.navigation.AnalyticsTrendsRoute
import app.moneytracker.core.navigation.AnalyticsWhyRoute
import app.moneytracker.core.navigation.Navigator
import app.moneytracker.core.navigation.Route
import app.moneytracker.feature.analytics.state.AnalyticsSession
import app.moneytracker.feature.analytics.state.ReportViewModel
import app.moneytracker.feature.analytics.ui.CalendarScreen
import app.moneytracker.feature.analytics.ui.CapitalScreen
import app.moneytracker.feature.analytics.ui.CategoriesScreen
import app.moneytracker.feature.analytics.ui.CategoryScreen
import app.moneytracker.feature.analytics.ui.CompareScreen
import app.moneytracker.feature.analytics.ui.IncomeExpenseScreen
import app.moneytracker.feature.analytics.ui.OpsScreen
import app.moneytracker.feature.analytics.ui.PaceScreen
import app.moneytracker.feature.analytics.ui.PlanFactScreen
import app.moneytracker.feature.analytics.ui.RecurringScreen
import app.moneytracker.feature.analytics.ui.ReserveScreen
import app.moneytracker.feature.analytics.ui.SummaryScreen
import app.moneytracker.feature.analytics.ui.TopScreen
import app.moneytracker.feature.analytics.ui.TrendsScreen
import app.moneytracker.feature.analytics.ui.WhyScreen
import org.koin.compose.koinInject

/** What a report screen may do outside itself. */
internal class ReportNav(val back: () -> Unit, val open: (Route) -> Unit)

fun NavGraphBuilder.analyticsGraph(navigator: Navigator) {
    val nav = ReportNav(back = navigator::navigateBack, open = navigator::navigateTo)
    composable<AnalyticsRoute> { AnalyticsScreen(AnalyticsRoute, nav) }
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
    composable<AnalyticsTopRoute> { AnalyticsScreen(AnalyticsTopRoute, nav) }
    composable<AnalyticsCalendarRoute> { AnalyticsScreen(AnalyticsCalendarRoute, nav) }
    composable<AnalyticsRecurringRoute> { AnalyticsScreen(AnalyticsRecurringRoute, nav) }
}

/** The screen of [route]; shared by the nav graph and the desktop preview. */
@Composable
internal fun AnalyticsScreen(route: Route, nav: ReportNav) {
    when (route) {
        AnalyticsRoute -> SummaryScreen(nav)
        is AnalyticsPaceRoute -> PaceScreen(route, nav)
        AnalyticsTrendsRoute -> TrendsScreen(nav)
        AnalyticsCategoriesRoute -> CategoriesScreen(nav)
        is AnalyticsCategoryRoute -> CategoryScreen(route, nav)
        is AnalyticsWhyRoute -> WhyScreen(route, nav)
        is AnalyticsOpsRoute -> OpsScreen(route, nav)
        AnalyticsCompareRoute -> CompareScreen(nav)
        AnalyticsIncomeExpenseRoute -> IncomeExpenseScreen(nav)
        AnalyticsCapitalRoute -> CapitalScreen(nav)
        AnalyticsPlanFactRoute -> PlanFactScreen(nav)
        AnalyticsReserveRoute -> ReserveScreen(nav)
        AnalyticsTopRoute -> TopScreen(nav)
        AnalyticsCalendarRoute -> CalendarScreen(nav)
        AnalyticsRecurringRoute -> RecurringScreen(nav)
        else -> error("Not an analytics route: $route")
    }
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
