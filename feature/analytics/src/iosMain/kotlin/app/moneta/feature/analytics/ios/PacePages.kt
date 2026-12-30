package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.AnalyticsFlowFilter
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowSelection
import app.moneta.core.analytics.flows
import app.moneta.core.analytics.report.EnvelopePaceDetail
import app.moneta.core.analytics.report.PaceBase
import app.moneta.core.analytics.report.PaceReport
import app.moneta.core.analytics.report.envelopePace
import app.moneta.core.analytics.report.pace
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.ui.abs
import app.moneta.feature.analytics.ui.dayOfMonth
import app.moneta.feature.analytics.ui.monthDayTicks
import app.moneta.feature.analytics.ui.number
import app.moneta.feature.analytics.ui.paceBaseName
import app.moneta.feature.analytics.ui.percentText
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.whole
import org.koin.core.Koin
import kotlin.uuid.Uuid

/** The shared pace has these two bases only. */
private val paceTitles = comparisonTitles.take(PaceBase.entries.size)

private fun <T> bases(base: PaceBase, page: ReportPage<PaceBase, T>) =
    ReportItem.Segments("base", paceTitles, base.ordinal) { index -> page.update { PaceBase.entries[index] } }

internal fun pacePage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, PaceBase.PREVIOUS_MONTH, navigator, { book, period, base -> book.pace(period, base) },
) { data, base, page ->
    val report = data.report
    +bases(base, page)
    +ReportItem.Hero(
        "Потрачено ${spanText(report.cumulative.size, report.isPartial)}",
        report.spent.text(),
        listOfNotNull(deltaNote(report.delta, base == PaceBase.AVERAGE_3, paceAgainst(report, data.today))),
    )
    +paceChart(report, report.cumulative, report.baseCumulative)
    if (report.envelopes.isEmpty()) return@ReportPage
    header("envelopes", "По конвертам", if (report.isPartial) "прошло ${percentText(report.elapsedRatio)}" else null)
    // Without money in the envelope everything spent is too much.
    val envelopes = report.envelopes.sortedByDescending { it.spentRatio ?: if (it.spent.amountMinor > 0) Double.MAX_VALUE else 0.0 }
    rows(
        envelopes.map { envelope ->
            val over = envelope.spent.amountMinor > envelope.budget.amountMinor
            RowUi(
                key = envelope.categoryId.text(),
                title = data.refs.categoryName(envelope.categoryId),
                amount = envelope.spent.text(),
                subtitle = "из ${envelope.budget.number()}",
                sign = data.refs.sign(envelope.categoryId),
                fraction = if (over) 1f else (envelope.spentRatio ?: 0.0).toFloat(),
                marker = envelope.elapsedRatio.toFloat().takeIf { report.isPartial },
                alarm = over,
                chevron = true,
                onClick = { navigator.openReport(IosReport(IosReportKind.Envelope, envelope.categoryId.text())) },
            )
        },
    )
}

private fun paceChart(report: PaceReport, spent: List<Money>, base: List<Money>, budget: Money? = null): ReportItem {
    val name = RuMonths.lowerNominative(report.month)
    val baseName = paceBaseName(report.month, report.base, report.baseMonthsUsed)
    return ReportItem.Card("chart", 222f) {
        LinesChart(
            values = spent.map { it.whole() },
            spoken = "График накопленных трат: $name, ${spent.lastOrNull()?.text().orEmpty()}",
            base = base.map { it.whole() },
            guide = budget?.whole()?.takeIf { it > 0 },
            count = report.days,
            labels = monthDayTicks(report.days).map { it to "${it + 1}" },
            legend = listOfNotNull(
                LegendUi(name, ChartColors.expense),
                LegendUi(baseName, IosTheme.colors.tertiary, dashed = true).takeIf { base.isNotEmpty() },
                budget?.let { LegendUi("в конверте ${it.number()}", IosTheme.colors.tint) },
            ),
            point = { day ->
                listOfNotNull(
                    RuMonths.day(dayOfMonth(report.month, day)),
                    spent.getOrNull(day)?.text(),
                    base.getOrNull(day)?.let { "${if (report.base == PaceBase.AVERAGE_3) "обычно" else baseName} ${it.text()}" },
                ).joinToString(" · ")
            },
        )
    }
}

private class EnvelopeData(val pace: PaceReport, val envelope: EnvelopePaceDetail?, val operations: FlowSelection)

/** The pace of one envelope and what was spent from it. */
internal fun envelopePage(koin: Koin, id: String, navigator: IosAnalyticsNavigator): IosReportScreen {
    val category = CategoryId(Uuid.parse(id))
    return ReportPage(
        koin, PaceBase.PREVIOUS_MONTH, navigator,
        { book, period, base ->
            val month = AnalyticsPeriod.Month(period.lastMonth)
            EnvelopeData(
                book.pace(period, base),
                book.envelopePace(category, period, base),
                book.flows(AnalyticsFlowFilter(month, categoryId = category, includeSubcategories = false)),
            )
        },
        title = { it.refs.categoryName(category) },
    ) { data, base, page ->
        val report = data.report.pace
        val envelope = data.report.envelope
        if (envelope == null) {
            +ReportItem.Empty("not-started", "wallet.bifold.fill", "Бюджет не начат")
            return@ReportPage
        }
        +bases(base, page)
        val over = envelope.remaining.amountMinor < 0
        val left = "${if (over) "перерасход" else "осталось"} ${envelope.remaining.abs().text()}"
        val against = envelope.baseThroughDay?.let { usual ->
            Money(envelope.spent.amountMinor - usual.amountMinor, usual.currency).difference(base == PaceBase.AVERAGE_3) + " " + paceAgainst(report, data.today)
        }
        +ReportItem.Hero("Потрачено ${spanText(report.cumulative.size, report.isPartial)}", envelope.spent.text(), listOfNotNull(left, against), alarm = over)
        +paceChart(report, envelope.cumulative, envelope.baseCumulative, envelope.budget)
        operations(data.report.operations, data, navigator) { null }
    }
}
