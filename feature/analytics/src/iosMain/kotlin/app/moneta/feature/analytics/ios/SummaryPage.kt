package app.moneta.feature.analytics.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.report.AnalyticsSummary
import app.moneta.core.analytics.report.CategoriesReport
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.report.PlanFactReport
import app.moneta.core.analytics.report.summary
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.IosBar
import app.moneta.core.designsystem.ios.IosHeroStyle
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.designsystem.text.ReportName
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.ui.budgetMonthUi
import app.moneta.feature.analytics.ui.missingRateText
import app.moneta.feature.analytics.ui.namesWithRest
import app.moneta.feature.analytics.ui.percentText
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.whole
import org.koin.core.Koin

private const val SHOWN_CATEGORIES = 4

/** «Ещё отчёты», in the order of the design. */
private val moreReports = listOf(
    IosReportKind.IncomeExpense, IosReportKind.PlanFact, IosReportKind.Trends, IosReportKind.Capital, IosReportKind.Reserve, IosReportKind.Age,
    IosReportKind.Top, IosReportKind.Payees, IosReportKind.Recurring, IosReportKind.Calendar, IosReportKind.Review,
)

/** The root of the tab: the budget of the month, the categories, the pace, the comparison and the way to the other reports. */
internal fun summaryPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, Unit, navigator, { book, period, _ -> book.summary(period) },
) { data, _, _ ->
    val summary = data.report
    fun open(kind: IosReportKind) = { navigator.openReport(IosReport(kind)) }
    val missing = data.book.warnings.size + summary.capital.warnings.size
    if (missing > 0) {
        +ReportItem.Note("missing", missingRateText(missing))
        gap("missing-gap", 8f)
    }
    +budgetCard(summary, data.refs, open(IosReportKind.Pace))
    +ReportItem.Card("categories", 230f, ReportName.Categories.title, open(IosReportKind.Categories)) { CategoriesLines(summary.categories, data.refs) }
    +ReportItem.Card("pace", 230f, ReportName.Pace.title, open(IosReportKind.Pace)) { PaceLines(summary.pace) }
    summary.compare.delta?.let { delta ->
        +ReportItem.Card("compare", 120f, ReportName.Compare.title, open(IosReportKind.Compare)) {
            Figure(delta.diff.text(AmountSign.Explicit), againstText(ComparisonBase.PREVIOUS, data.clip, data.today))
        }
    }
    header("more", "Ещё отчёты")
    rows(moreReports.map { RowUi("more-${it.name}", it.title, chevron = true, onClick = open(it)) })
}

private fun budgetCard(summary: AnalyticsSummary, refs: AnalyticsRefs, onClick: () -> Unit): ReportItem {
    if (summary.planFact == PlanFactReport.BudgetNotStarted) {
        return ReportItem.Card("budget", 90f, "Бюджет месяца", onClick) { Quiet("Бюджет не начат") }
    }
    val ui = budgetMonthUi(summary.pace)
    val passed = ui.marker?.let { "прошло ${percentText(summary.pace.elapsedRatio)}" }
    return ReportItem.Card("budget", 190f, ui.title, onClick) {
        val colors = IosTheme.colors
        Quiet(ui.label)
        FittedText(ui.value, IosHeroStyle.Large, if (ui.over) colors.red else colors.label, Modifier.clearAndSetSemantics { contentDescription = spokenAmount(ui.value) })
        IosBar(ui.fraction, Modifier.padding(vertical = 6.dp), marker = ui.marker, alarm = ui.over)
        if (IosTheme.type.large) {
            Quiet(ui.spentLine)
            passed?.let { Quiet(it) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Quiet(ui.spentLine, Modifier.weight(1f))
                passed?.let { Quiet(it) }
            }
        }
        if (ui.overspent.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                MtIcon("error", size = 16.dp, tint = colors.red)
                WordsText("Перерасход: " + namesWithRest(ui.overspent.map(refs::categoryName)), IosTheme.type.subheadline, colors.red)
            }
        }
        ui.uncategorizedLine?.let { Quiet(it) }
    }
}

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) =
    WordsText(text, IosTheme.type.subheadline.tabular(), IosTheme.colors.secondary, modifier.clearAndSetSemantics { contentDescription = spokenAmount(text) })

@Composable
private fun Figure(amount: String, note: String) {
    FittedText(amount, IosHeroStyle.Large, IosTheme.colors.label, Modifier.clearAndSetSemantics { contentDescription = spokenAmount(amount) })
    Quiet(note)
}

@Composable
private fun CategoriesLines(report: CategoriesReport, refs: AnalyticsRefs) {
    val rows = report.rows.filter { it.amount.amountMinor > 0 }.take(SHOWN_CATEGORIES)
    if (rows.isEmpty()) return Quiet("Расходов нет")
    val most = rows.first().amount.amountMinor.toFloat()
    val type = IosTheme.type
    val bold = type.body.tabular().copy(fontWeight = FontWeight.SemiBold)
    rows.forEach { row ->
        val name = refs.categoryName(row.categoryId)
        val amount = row.amount.text()
        Column(
            Modifier.fillMaxWidth().padding(bottom = 6.dp).clearAndSetSemantics { contentDescription = "$name, ${spokenAmount(amount)}" },
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (type.large) {
                WordsText(name, type.body, IosTheme.colors.label)
                FittedText(amount, bold, IosTheme.colors.label)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    WordsText(name, type.body, IosTheme.colors.label, Modifier.weight(1f))
                    WordsText(amount, bold, IosTheme.colors.label, maxLines = 1)
                }
            }
            IosBar(row.amount.amountMinor / most)
        }
    }
}

@Composable
private fun PaceLines(report: PaceReport) {
    Figure(report.spent.text(), spanText(report.cumulative.size, report.isPartial))
    LinesChart(
        values = report.cumulative.map { it.whole() },
        spoken = "График накопленных трат",
        base = report.baseCumulative.map { it.whole() },
        count = report.days,
        height = 110.dp,
    )
}

internal val PaceReport.days: Int get() = month.lastDay.day
internal val PaceReport.isPartial: Boolean get() = cumulative.size < days
