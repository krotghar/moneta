package app.moneta.feature.analytics.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.report.IncomeExpense
import app.moneta.core.analytics.report.PlanFactCell
import app.moneta.core.analytics.report.PlanFactReport
import app.moneta.core.analytics.report.incomeExpense
import app.moneta.core.analytics.report.planFact
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.WholeWords
import app.moneta.core.designsystem.ios.tabular
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.state.label
import app.moneta.feature.analytics.ui.matrixCell
import app.moneta.feature.analytics.ui.missingRateText
import app.moneta.feature.analytics.ui.monthHeading
import app.moneta.feature.analytics.ui.savingsRateText
import app.moneta.feature.analytics.ui.savingsTransfersLine
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.whole
import kotlinx.datetime.YearMonth
import org.koin.core.Koin

/** [params] — the month whose bars were touched. */
internal fun incomeExpensePage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage<YearMonth?, _>(
    koin, null, navigator, { book, period, _ -> book.incomeExpense(period, BAR_MONTHS) }, onPeriod = { _, _ -> null },
) { data, picked, page ->
    val months = data.report.months
    if (data.book.warnings.isNotEmpty()) +ReportItem.Note("missing", missingRateText(data.book.warnings.size))
    val chosen = months.indexOfFirst { it.month == picked }.takeIf { it >= 0 } ?: months.lastIndex.takeIf { data.period is AnalyticsPeriod.Month }
    +ReportItem.Card("chart", 226f) {
        BarsChart(
            groups = months.map { listOf(it.values.income.whole(), it.values.expense.whole()) },
            labels = months.map { RuMonths.short(it.month) },
            colors = listOf(ChartColors.income, ChartColors.expense),
            selected = chosen,
            spoken = months.joinToString(", ") { "${RuMonths.lowerNominative(it.month)}: доходы ${it.values.income.text()}, расходы ${it.values.expense.text()}" },
            onSelect = { index -> page.choose { shown -> months[index].month.takeIf { it != shown } } },
        )
        Spacer(Modifier.height(4.dp))
        Legend(listOf(LegendUi("доходы", ChartColors.income), LegendUi("расходы", ChartColors.expense)))
    }
    if (chosen == null) {
        header("month", data.period.label())
        rows(moneyRows(data.report.totals))
    } else {
        val month = months[chosen]
        header("month", monthHeading(month.month, month.isPartial, month.through, months.last().month))
        rows(moneyRows(month.values))
    }
}

private fun moneyRows(values: IncomeExpense): List<RowUi> =
    listOfNotNull(
        RowUi("income", "Доходы", values.income.text(AmountSign.Explicit), amountTone = if (values.income.amountMinor > 0) RowTone.Income else RowTone.Plain),
        RowUi("expense", "Расходы", values.expense.text(AmountSign.Minus)),
        RowUi("savings", "Сбережения", values.savings.text(AmountSign.Explicit)),
        savingsTransfersLine(values.savingsTransfers)?.let { (label, amount) -> RowUi("transfers", label.replaceFirstChar { it.uppercase() }, amount) },
        values.savingsRate?.let { RowUi("rate", "Норма сбережений", savingsRateText(it)) },
    )

internal fun planFactPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, Unit, navigator, { book, period, _ -> book.planFact(period) },
) { data, _, _ ->
    val report = data.report as? PlanFactReport.Ready
    if (report == null) {
        +ReportItem.Empty("not-started", "wallet.bifold.fill", "Бюджет не начат")
        return@ReportPage
    }
    // Steady overspending first, as the report itself puts it.
    val rows = report.envelopes.filter { envelope -> envelope.cells.any { it.spentRatio != null } }.map { MatrixUi(it.categoryId.text(), data.refs.categoryName(it.categoryId), report.months, it.cells) } +
        MatrixUi(null, "Всего", report.months, report.totals)
    +ReportItem.Matrix(MatrixUi("months", "Конверт", report.months, null), RowPlace.of(0, rows.size + 1), null)
    rows.forEachIndexed { index, row ->
        +ReportItem.Matrix(row, RowPlace.of(index + 1, rows.size + 1), row.id?.let { id -> { navigator.openReport(IosReport(IosReportKind.Envelope, id)) } })
    }
}

/** An envelope by months; without [cells] — the heads of the columns. */
internal class MatrixUi(val id: String?, val name: String, val months: List<YearMonth>, val cells: List<PlanFactCell>?)

private const val LARGE_COLUMNS = 2

@Composable
internal fun MatrixRow(ui: MatrixUi, place: RowPlace, onClick: (() -> Unit)?) {
    val type = IosTheme.type
    val colors = IosTheme.colors
    val columns = if (type.large) LARGE_COLUMNS else ui.months.size
    val cells = ui.cells?.map(::matrixCell)?.takeLast(columns)
    val months = ui.months.takeLast(columns)
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val spoken = if (cells == null) "" else months.zip(cells).joinToString(", ", "${ui.name}, ") { (month, cell) ->
        "${RuMonths.lowerNominative(month)} ${cell?.text ?: "нет"}${if (cell?.over == true) ", перерасход" else ""}"
    }
    GroupCell(place) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (onClick == null) Modifier else Modifier.clickable(touches, indication = null, onClick = onClick))
                .background(if (pressed) colors.pressed else colors.cell)
                .heightIn(min = 44.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .clearAndSetSemantics {
                    contentDescription = spoken
                    if (onClick != null) {
                        role = Role.Button
                        onClick { onClick(); true }
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WholeWords(ui.name, type.subheadline, if (cells == null) colors.secondary else colors.label, Modifier.weight(1.45f))
            months.forEachIndexed { index, month ->
                val cell = cells?.get(index)
                val style = type.subheadline.tabular().copy(textAlign = TextAlign.End)
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    if (cell?.over == true) SfSymbol("exclamationmark.circle.fill", 9f, colors.red)
                    val text = if (cells == null) RuMonths.short(month) else cell?.text ?: "—"
                    val color = if (cells == null || cell == null) colors.secondary else if (cell.over) colors.red else colors.label
                    FittedText(text, if (cell?.over == true) style.copy(fontWeight = type.headline.fontWeight) else style, color, Modifier.weight(1f, fill = false))
                }
            }
        }
    }
}
