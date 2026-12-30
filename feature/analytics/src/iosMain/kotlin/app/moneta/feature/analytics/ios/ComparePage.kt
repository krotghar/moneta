package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.report.CategoryDelta
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.compare
import app.moneta.feature.analytics.ui.comparisonBaseOptions
import app.moneta.feature.analytics.ui.deltaHintText
import app.moneta.feature.analytics.ui.number
import app.moneta.feature.analytics.ui.signedPercentText
import org.koin.core.Koin

internal fun comparePage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, ComparisonBase.PREVIOUS, navigator, { book, period, base -> book.compare(period, base) },
) { data, base, page ->
    val report = data.report
    val average = base == ComparisonBase.AVERAGE_3
    +ReportItem.Segments("base", comparisonBaseOptions(data.period, short = true), base.ordinal) { index -> page.update { ComparisonBase.entries[index] } }
    val delta = report.delta
    if (delta == null) {
        +ReportItem.Empty("no-base", "calendar", "За этот период данных нет")
        return@ReportPage
    }
    +ReportItem.Hero(againstText(base, report.clip, data.today).replaceFirstChar { it.uppercase() }, delta.diff.difference(average))
    fun group(key: String, word: String, moved: List<CategoryDelta>, kind: IosReportKind) {
        if (moved.isEmpty()) return
        header(key, comparedTitle(word, base, report.clip))
        rows(
            moved.map { row ->
                RowUi(
                    key = "$key-${row.categoryId.value}",
                    title = data.refs.categoryName(row.categoryId),
                    amount = row.delta.diff.difference(average),
                    subtitle = deltaHintText(row.hint) ?: "${row.delta.base.number()} → ${row.delta.current.number()}",
                    second = row.delta.ratio?.let(::signedPercentText),
                    sign = data.refs.sign(row.categoryId),
                    chevron = true,
                    onClick = { navigator.openReport(IosReport(kind, row.categoryId.text(), base = base)) },
                )
            },
        )
    }
    group("more", "Больше", report.increased, IosReportKind.Why)
    group("less", "Меньше", report.decreased, IosReportKind.Category)
}
