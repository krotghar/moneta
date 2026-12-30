package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.report.CapitalPoint
import app.moneta.core.analytics.report.CapitalReport
import app.moneta.core.analytics.report.capital
import app.moneta.core.designsystem.chart.AxisLabel
import app.moneta.core.designsystem.chart.LineChart
import app.moneta.core.designsystem.chart.LineSeries
import app.moneta.core.designsystem.chart.ScrubTooltip
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.text.ReportName
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.ReportData
import kotlin.math.abs
import kotlinx.datetime.yearMonth

private const val CAPITAL_MONTHS = 12

@Composable
internal fun CapitalScreen(nav: ReportNav) {
    val viewModel = reportViewModel("capital", Unit) { book, period, _ -> book.capital(period, CAPITAL_MONTHS) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    ReportScaffold(
        title = ReportName.Capital.title,
        state = state,
        onBack = nav.back,
        onPeriodChange = viewModel::setPeriod,
        verticalSpacing = 6.dp,
    ) { data ->
        if (data.book.isEmpty && data.report.points.all { it.total.amountMinor == 0L }) {
            item { NoOperationsNote(nav) }
            return@ReportScaffold
        }
        val report = data.report
        item(key = "head") { CapitalHead(data) }
        if (report.warnings.isNotEmpty()) item { MissingRatePlate(report.warnings.size) }
        item(key = "chart") { CapitalChart(report) }
        item(key = "parts-head") { ReportSectionHeader("Из чего сейчас") }
        val parts = compositionParts(data)
        val maxAbs = parts.maxOfOrNull { abs(it.amount.amountMinor) }?.takeIf { it > 0 } ?: 1L
        parts.forEach { part -> item { PartRow(part, abs(part.amount.amountMinor).toFloat() / maxAbs) } }
        item {
            Text(
                "Валюта — по курсу ЦБ на конец каждого месяца, прошлое задним числом не пересчитывается. Кредиты вычитаются.",
                style = MonetaTheme.typography.bodySmall,
                color = MonetaTheme.colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun CapitalHead(data: ReportData<CapitalReport>) {
    val report = data.report
    val label = if (report.asOf == data.today) "Все счета и долги на сегодня" else "Все счета и долги на ${RuDates.dayMonth(report.asOf)}"
    val months = report.points.size
    val note = "${report.changeSinceMonthStart.text(AmountSign.Explicit)} с начала ${RuDates.genitive(report.asOf.yearMonth)} · " +
        "${report.changeOverWindow.text(AmountSign.Explicit)} за $months ${monthsWord(months)}"
    MoneyHero(label, report.total.text(AmountSign.Auto), note)
}

@Composable
private fun CapitalChart(report: CapitalReport) {
    val points = report.points
    val values = points.map { it.total.whole() }
    val low = values.min()
    val high = values.max()
    val pad = maxOf((high - low) / 8, 1L)
    val last = points.lastIndex
    val labelIndices = listOf(0, last / 4 + 1, last * 2 / 3, last).distinct().filter { it in points.indices }
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LineChart(
            series = listOf(LineSeries(values, MonetaTheme.colors.primary, fill = true)),
            contentDescription = "Капитал с ${RuDates.nominative(points.first().month)} ${points.first().month.year} " +
                "по ${RuDates.nominative(points.last().month)} ${points.last().month.year}: " +
                "от ${points.first().total.text(AmountSign.Auto)} до ${points.last().total.text(AmountSign.Auto)}",
            xLabels = labelIndices.map { index ->
                val month = points[index].month
                AxisLabel(index, if (index == 0) "${RuDates.monthShort(month)} ${month.year}" else RuDates.monthShort(month))
            },
            height = 196.dp,
            todayIndex = last,
            yMin = if (low >= 0) maxOf(0L, low - pad) else low - pad,
            tooltip = { index -> ScrubTooltip(RuDates.dayMonth(points[index].date), pointLines(points[index])) },
            pointDescription = { index -> (listOf(RuDates.dayMonth(points[index].date)) + pointLines(points[index])).joinToString(", ") },
        )
        Text(
            "Палец на графике — капитал на конец месяца.",
            style = MonetaTheme.typography.bodySmall,
            color = MonetaTheme.colors.onSurfaceVariant,
        )
    }
}

private fun pointLines(point: CapitalPoint): List<String> =
    listOf(point.total.text(AmountSign.Auto), "${point.change.number(AmountSign.Explicit)} за месяц")

/** One line of «Из чего сейчас». [note] goes after the name in a smaller font. */
private class CapitalPart(val name: String, val note: String?, val amount: Money, val sign: AmountSign)

private fun compositionParts(data: ReportData<CapitalReport>): List<CapitalPart> {
    val composition = data.report.composition
    val main = data.book.mainCurrency
    val refs = data.refs
    fun ownNote(balance: Money): String? =
        if (balance.currency == main) null else "· ${formatAmount(balance, AmountSign.Auto, wholeUnits = true)}"
    return buildList {
        val budget = composition.budgetAccounts
        if (budget.count > 0) add(CapitalPart("Бюджетные счета", "· ${budget.count}", budget.amount, AmountSign.Auto))
        composition.offBudget.sortedByDescending { it.amount.amountMinor }.forEach { part ->
            add(CapitalPart(refs.accountName(part.accountId) ?: "Счёт", ownNote(part.balance), part.amount, AmountSign.Auto))
        }
        if (composition.debts.amountMinor != 0L) {
            add(CapitalPart("Долги", "· мне должны − я должен", composition.debts, AmountSign.Explicit))
        }
        composition.loans.forEach { part ->
            add(CapitalPart(refs.accountName(part.accountId) ?: "Кредит", ownNote(part.balance) ?: "· кредит", part.amount, AmountSign.Auto))
        }
    }
}

@Composable
private fun PartRow(part: CapitalPart, fraction: Float) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    val negative = part.amount.amountMinor < 0
    val barShape = RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildAnnotatedString {
                    append(part.name)
                    if (part.note != null) {
                        withStyle(SpanStyle(fontSize = 12.sp, color = colors.onSurfaceVariant)) { append(" ${part.note}") }
                    }
                },
                style = typography.bodyMedium,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                withCurrencyGlyphs(part.amount.text(part.sign)),
                style = MonetaTheme.amountTypography.medium.copy(fontSize = 15.sp, lineHeight = 22.sp),
                color = colors.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(barShape).background(colors.surfaceContainerHighest)) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0.015f, 1f))
                    .fillMaxHeight()
                    .clip(barShape)
                    .alpha(if (negative) 0.35f else 0.7f)
                    .background(if (negative) colors.onSurfaceVariant else colors.primary),
            )
        }
    }
}
