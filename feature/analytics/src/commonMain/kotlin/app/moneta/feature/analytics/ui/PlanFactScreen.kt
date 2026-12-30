package app.moneta.feature.analytics.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.report.EnvelopePlanFact
import app.moneta.core.analytics.report.PlanFactCell
import app.moneta.core.analytics.report.PlanFactReport
import app.moneta.core.analytics.report.planFact
import app.moneta.core.designsystem.component.BudgetMatrixCell
import app.moneta.core.designsystem.component.BudgetMatrixHeader
import app.moneta.core.designsystem.component.BudgetMatrixRow
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.designsystem.text.ReportName
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.navigation.AnalyticsPaceRoute
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.AnalyticsRefs
import kotlin.math.roundToInt

@Composable
internal fun PlanFactScreen(nav: ReportNav) {
    val viewModel = reportViewModel("plan-fact", Unit) { book, period, _ -> book.planFact(period) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReportScaffold(
        title = ReportName.PlanFact.title,
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
    ) { data ->
        val report = data.report
        if (report !is PlanFactReport.Ready) {
            item {
                CenteredNote(
                    icon = "account_balance_wallet",
                    title = "Бюджет ещё не начат",
                    text = "План и факт появятся, когда на вкладке «Бюджет» будут распределены деньги по конвертам.",
                )
            }
            return@ReportScaffold
        }
        val partial = report.totals.lastOrNull()?.takeIf { it.isPartial }
        item {
            val tail = partial?.let { " ${RuDates.monthName(it.month, it.month.year)} — ${throughDayText(data.today)}." }.orEmpty()
            Text(
                "Доля распределённого, которую потратили: больше 100 % — перерасход.$tail",
                style = MonetaTheme.typography.bodySmall,
                color = MonetaTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        item { BudgetMatrixHeader(report.months.map(RuDates::monthShort)) }
        val (stable, rest) = report.envelopes.partition { it.isStableOverspending }
        fun open(envelope: EnvelopePlanFact) = nav.open(AnalyticsPaceRoute(envelope.categoryId.value.toString()))
        if (stable.isNotEmpty()) {
            item {
                val over = MonetaTheme.extendedColors.budgetOver
                ReportSectionHeader(
                    overspendingTitle(stable.map { it.overspentMonths }, report.months.size),
                    icon = "error",
                    color = over,
                )
            }
            stable.forEach { envelope ->
                item { EnvelopeRow(envelope, data.refs) { open(envelope) } }
                item {
                    Text(
                        withCurrencyGlyphs(overspendingNote(envelope)),
                        style = MonetaTheme.typography.bodySmall,
                        color = MonetaTheme.colors.onSurfaceVariant,
                        modifier = Modifier.padding(start = 36.dp, bottom = 4.dp),
                    )
                }
            }
            if (rest.isNotEmpty()) item { ReportSectionHeader("Остальные конверты") }
        }
        rest.forEach { envelope -> item { EnvelopeRow(envelope, data.refs) { open(envelope) } } }
        item { BudgetMatrixRow("Всего", report.totals.map(::matrixCell), emphasized = true) }
    }
}

@Composable
private fun EnvelopeRow(envelope: EnvelopePlanFact, refs: AnalyticsRefs, onClick: () -> Unit) {
    BudgetMatrixRow(
        name = refs.categoryName(envelope.categoryId),
        cells = envelope.cells.map(::matrixCell),
        avatar = refs.avatar(envelope.categoryId),
        onClick = onClick,
    )
}

/** «96 %»; without an allocation — «—». Red only when the shown percent is above 100: «100 %» in red reads as a mistake. */
internal fun matrixCell(cell: PlanFactCell): BudgetMatrixCell? {
    val ratio = cell.spentRatio ?: return null
    val percent = (ratio * 100).roundToInt()
    return BudgetMatrixCell(
        "$percent\u00A0%",
        ratio.toFloat(),
        over = ratio > 1.0 && percent > 100,
        partial = cell.isPartial,
        paid = cell.spent == cell.allocated,
    )
}

/** «Распределено 30 000, тратится в среднем 33 300 ֏». */
internal fun overspendingNote(envelope: EnvelopePlanFact): String {
    val average = "тратится в среднем ${nearAmount(envelope.averageSpent)}"
    return if (envelope.allocatedLast.amountMinor > 0) {
        "Распределено ${envelope.allocatedLast.number()}, $average"
    } else {
        "Сейчас не распределено, $average"
    }
}
