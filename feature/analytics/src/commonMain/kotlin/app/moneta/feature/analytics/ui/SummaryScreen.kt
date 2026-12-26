package app.moneta.feature.analytics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.report.PlanFactReport
import app.moneta.core.analytics.report.TrendsReport
import app.moneta.core.analytics.report.summary
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.navigation.AnalyticsCategoriesRoute
import app.moneta.core.navigation.AnalyticsCompareRoute
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.core.navigation.AnalyticsTrendsRoute
import app.moneta.core.navigation.ImportRoute
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.ui.wide.WideAnalytics

/** Root of the «Аналитика» tab: the summary, whose reports open as screens; on a wide window — [WideAnalytics]. */
@Composable
internal fun SummaryScreen(nav: ReportNav) {
    if (isWideLayout()) WideAnalytics(nav) else Summary(nav)
}

/** The widgets of all reports from one `summary(period)`. */
@Composable
private fun Summary(nav: ReportNav) {
    val viewModel = reportViewModel("summary", Unit) { book, period, _ -> book.summary(period) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReportScaffold(
        title = "Аналитика",
        state = state,
        onBack = null,
        onPeriodChange = viewModel::setPeriod,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        verticalSpacing = 12.dp,
    ) { data ->
        val summary = data.report
        if (summary.isEmpty) {
            item("empty") {
                CenteredNote(
                    icon = "insights",
                    title = "Пока нечего считать",
                    text = "Отчёты появятся после первых операций на бюджетных счетах. Историю можно перенести из Дзен-мани.",
                    actions = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MtButton("Добавить операцию", { nav.open(OperationEditorRoute()) }, variant = ButtonVariant.Tonal)
                            MtButton("Импорт", { nav.open(ImportRoute) }, variant = ButtonVariant.Text)
                        }
                    },
                )
            }
            return@ReportScaffold
        }
        val missing = data.book.warnings.size + summary.capital.warnings.size
        if (missing > 0) item("warnings") { MissingRatePlate(missing) }
        item("budget") {
            if (summary.planFact == PlanFactReport.BudgetNotStarted) {
                BudgetNotStartedCard { nav.open(PaceRoute) }
            } else {
                BudgetMonthCard(summary.pace, data.refs) { nav.open(PaceRoute) }
            }
        }
        item("categories") {
            CategoriesCard(summary.categories, data.refs) {
                nav.open(AnalyticsCategoriesRoute)
            }
        }
        item("pace") { PaceCard(summary.pace) { nav.open(PaceRoute) } }
        item("compare") {
            CompareCard(summary.compare, data.period, data.refs) {
                nav.open(AnalyticsCompareRoute)
            }
        }
        val trends = summary.trends
        if (trends is TrendsReport.Ready && trendsAsCard(trends)) {
            item("trends") {
                TrendsCard(trends, data.refs) { nav.open(AnalyticsTrendsRoute) }
            }
        }
        item("more-head") { ReportSectionHeader("Ещё отчёты") }
        item("more") { MoreReportsList(moreReports(summary), nav.open) }
    }
}

private val PaceRoute = AnalyticsPaceRoute()
