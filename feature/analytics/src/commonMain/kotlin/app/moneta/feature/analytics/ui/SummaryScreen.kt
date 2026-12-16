package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.moneta.core.analytics.report.PlanFactReport
import app.moneta.core.analytics.report.TrendsReport
import app.moneta.core.analytics.report.summary
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtListDetail
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.navigation.AnalyticsCategoriesRoute
import app.moneta.core.navigation.AnalyticsCompareRoute
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.core.navigation.AnalyticsTrendsRoute
import app.moneta.core.navigation.ImportRoute
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.Route
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel

/**
 * Root of the «Аналитика» tab. Narrow — the summary, a report opens as a screen of its own; wide — the summary at the
 * left and the open report at the right ([initialReport] until another one is chosen).
 */
@Composable
internal fun SummaryScreen(nav: ReportNav, initialReport: Route = DefaultPaneReport) {
    val wide = isWideLayout()
    val pane = viewModel(key = "report-pane") { ReportPaneModel(initialReport) }
    val opened = pane.stack.first()
    MtListDetail(
        selected = opened,
        list = {
            SummaryPane(
                opened = opened.route.takeIf { wide },
                open = { route -> if (wide) pane.show(route) else nav.open(route) },
                nav = nav,
            )
        },
        detail = { ReportPane(pane, nav) },
        listWidth = SummaryWidth,
        modifier = Modifier.background(MonetaTheme.colors.surface),
    )
}

/** The widgets of all reports from one `summary(period)`; [opened] — the report open at the right of a wide window. */
@Composable
private fun SummaryPane(opened: Route?, open: (Route) -> Unit, nav: ReportNav) {
    val viewModel = reportViewModel("summary", Unit) { book, period, _ -> book.summary(period) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wide = opened != null
    val paceCard = openedCard(wide, opened == PaceRoute)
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
                BudgetNotStartedCard(paceCard) { open(PaceRoute) }
            } else {
                BudgetMonthCard(summary.pace, data.refs, paceCard) { open(PaceRoute) }
            }
        }
        item("categories") {
            CategoriesCard(summary.categories, data.refs, openedCard(wide, opened == AnalyticsCategoriesRoute)) {
                open(AnalyticsCategoriesRoute)
            }
        }
        item("pace") { PaceCard(summary.pace, paceCard) { open(PaceRoute) } }
        item("compare") {
            CompareCard(summary.compare, data.period, data.refs, openedCard(wide, opened == AnalyticsCompareRoute)) {
                open(AnalyticsCompareRoute)
            }
        }
        val trends = summary.trends
        if (trends is TrendsReport.Ready && trendsAsCard(trends)) {
            item("trends") {
                TrendsCard(trends, data.refs, openedCard(wide, opened == AnalyticsTrendsRoute)) { open(AnalyticsTrendsRoute) }
            }
        }
        item("more-head") { ReportSectionHeader("Ещё отчёты") }
        item("more") { MoreReportsList(moreReports(summary), open, opened, wide) }
    }
}

/** A summary card on a wide window: outlined while its report is open at the right, and read as selected. */
@Composable
private fun openedCard(wide: Boolean, isOpened: Boolean): Modifier {
    if (!wide) return Modifier
    val outline = if (isOpened) Modifier.border(2.dp, MonetaTheme.colors.primary, MtShapes.lg) else Modifier
    return Modifier.semantics { selected = isOpened }.then(outline)
}

private val PaceRoute = AnalyticsPaceRoute()

/** The summary column of a wide window: the phone width, so the cards look as they do there. */
private val SummaryWidth = 400.dp
