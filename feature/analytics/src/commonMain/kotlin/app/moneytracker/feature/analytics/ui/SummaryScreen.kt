package app.moneytracker.feature.analytics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneytracker.core.analytics.report.PlanFactReport
import app.moneytracker.core.analytics.report.TrendsReport
import app.moneytracker.core.analytics.report.summary
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.navigation.AnalyticsCalendarRoute
import app.moneytracker.core.navigation.AnalyticsCapitalRoute
import app.moneytracker.core.navigation.AnalyticsCategoriesRoute
import app.moneytracker.core.navigation.AnalyticsCompareRoute
import app.moneytracker.core.navigation.AnalyticsIncomeExpenseRoute
import app.moneytracker.core.navigation.AnalyticsPaceRoute
import app.moneytracker.core.navigation.AnalyticsPlanFactRoute
import app.moneytracker.core.navigation.AnalyticsRecurringRoute
import app.moneytracker.core.navigation.AnalyticsReserveRoute
import app.moneytracker.core.navigation.AnalyticsTopRoute
import app.moneytracker.core.navigation.AnalyticsTrendsRoute
import app.moneytracker.core.navigation.ImportRoute
import app.moneytracker.core.navigation.OperationEditorRoute
import app.moneytracker.feature.analytics.navigation.ReportNav
import app.moneytracker.feature.analytics.navigation.reportViewModel

/** Root of the «Аналитика» tab: the widgets of all reports from one `summary(period)`. */
@Composable
internal fun SummaryScreen(nav: ReportNav) {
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
        item("pace") { PaceCard(summary.pace) { nav.open(AnalyticsPaceRoute()) } }
        item("trends") {
            when (val trends = summary.trends) {
                is TrendsReport.Ready -> TrendsCard(trends, data.refs) { nav.open(AnalyticsTrendsRoute) }
                is TrendsReport.NotEnoughHistory -> TrendsPlaceholderCard(trends)
            }
        }
        item("categories") { CategoriesCard(summary.categories, data.refs) { nav.open(AnalyticsCategoriesRoute) } }
        item("income") { IncomeExpenseCard(summary.incomeExpense, data.period) { nav.open(AnalyticsIncomeExpenseRoute) } }
        item("capital") { CapitalCard(summary.capital) { nav.open(AnalyticsCapitalRoute) } }
        item("plan") {
            when (val plan = summary.planFact) {
                is PlanFactReport.Ready -> PlanFactCard(plan, data.period, data.refs) { nav.open(AnalyticsPlanFactRoute) }
                PlanFactReport.BudgetNotStarted -> PlanFactNotStartedCard { nav.open(AnalyticsPlanFactRoute) }
            }
        }
        item("compare") { CompareCard(summary.compare, data.period, data.refs) { nav.open(AnalyticsCompareRoute) } }
        item("recurring") {
            RecurringCard(summary.recurring, data.book.fullMonthsOfHistory) { nav.open(AnalyticsRecurringRoute) }
        }
        item("top") { TopCard(summary.top, data.refs) { nav.open(AnalyticsTopRoute) } }
        item("calendar") { CalendarCard(summary.calendar, summary.weekdays) { nav.open(AnalyticsCalendarRoute) } }
        item("reserve") { ReserveCard(summary.reserve) { nav.open(AnalyticsReserveRoute) } }
    }
}
