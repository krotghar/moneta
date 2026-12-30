package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowSelection
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.report.CategoryDetail
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.TrendDirection
import app.moneta.core.analytics.report.categories
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.tag.TagId
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.ui.CategoriesParams
import app.moneta.feature.analytics.ui.CategoryParams
import app.moneta.feature.analytics.ui.CategoryReport
import app.moneta.feature.analytics.ui.categoryReport
import app.moneta.feature.analytics.ui.comparisonBaseOptions
import app.moneta.feature.analytics.ui.groupByDay
import app.moneta.feature.analytics.ui.percentText
import app.moneta.feature.analytics.ui.signedFlowsText
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.trendPlateTitle
import app.moneta.feature.analytics.ui.whole
import kotlin.uuid.Uuid
import kotlinx.datetime.YearMonth
import org.koin.core.Koin

/** The months of the bars; the screen has room for no more. */
internal const val BAR_MONTHS = 7

internal fun CategoryId.text(): String = value.toString()

internal fun categoriesPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, CategoriesParams(ComparisonBase.PREVIOUS, null), navigator, { book, period, params -> book.categories(period, params.base, params.tagId) },
) { data, params, page ->
    val report = data.report
    val base = params.base
    val average = base == ComparisonBase.AVERAGE_3
    +ReportItem.Segments("base", comparisonBaseOptions(data.period, short = true), base.ordinal) { index -> page.update { it.copy(base = ComparisonBase.entries[index]) } }
    tagChip(data.refs, params.tagId) { tag -> page.choose { it.copy(tagId = tag) } }
    +ReportItem.Hero("Всего ${spanText(report.clip)}", report.total.text(), listOfNotNull(deltaNote(report.totalDelta, average, againstText(base, report.clip, data.today))))
    if (report.rows.isEmpty()) {
        +ReportItem.Empty("none", "bar_chart", "Расходов нет")
        return@ReportPage
    }
    val most = report.rows.maxOf { it.amount.amountMinor }.coerceAtLeast(1).toFloat()
    rows(
        report.rows.map { row ->
            RowUi(
                key = row.categoryId.text(),
                title = data.refs.categoryName(row.categoryId),
                amount = row.amount.text(),
                subtitle = if (row.amount.amountMinor > 0) percentText(row.share) else null,
                second = row.delta?.diff?.difference(average),
                sign = data.refs.sign(row.categoryId),
                fraction = row.amount.amountMinor / most,
                chevron = true,
                onClick = { navigator.openReport(IosReport(IosReportKind.Category, row.categoryId.text(), tag = params.tagId?.value?.toString())) },
            )
        },
    )
}

/** The choice of a tag; without tags there is nothing to choose. */
private fun ReportLines.tagChip(refs: AnalyticsRefs, chosen: TagId?, onChoose: (TagId?) -> Unit) {
    val tags = refs.tags.filter { !it.archived || it.id == chosen }
    if (tags.isEmpty()) return
    val name = chosen?.let { "#${refs.tagName(it).orEmpty()}" } ?: "Все метки"
    val choices = listOf(MenuChoice("Все метки", chosen == null) { onChoose(null) }) + tags.map { MenuChoice(it.name, it.id == chosen) { onChoose(it.id) } }
    +ReportItem.Chip("tag", "Метка", name, chosen != null, choices)
}

/** [month] — the bar that was touched. */
private data class CategoryView(val filter: CategoryParams = CategoryParams(), val month: YearMonth? = null)

internal fun categoryPage(koin: Koin, id: String, tag: String?, navigator: IosAnalyticsNavigator): IosReportScreen {
    val category = CategoryId(Uuid.parse(id))
    return ReportPage(
        koin, CategoryView(CategoryParams(tagId = tag?.let { TagId(Uuid.parse(it)) })), navigator, { book, period, view -> categoryReport(book, category, period, view.filter) },
        title = { it.refs.categoryName(category) },
        onPeriod = { view, period -> CategoryView(view.filter.forPeriod(period)) },
    ) { data, view, page ->
        val report = data.report
        val detail = report.detail
        val months = detail.months.takeLast(BAR_MONTHS)
        val chosen = months.indexOfFirst { it.month == view.month }.takeIf { it >= 0 } ?: months.lastIndex.takeIf { data.period is AnalyticsPeriod.Month }
        if (tag != null) tagChip(data.refs, view.filter.tagId) { value -> page.choose { it.copy(filter = it.filter.copy(tagId = value)) } }
        +categoryHero(data, detail, chosen?.let { months[it].month })
        +ReportItem.Card("chart", 202f) {
            BarsChart(
                groups = months.map { listOf(it.amount.whole()) },
                labels = months.map { RuDates.monthShort(it.month) },
                colors = listOf(ChartColors.expense),
                selected = chosen,
                spoken = months.joinToString(", ") { "${RuDates.nominative(it.month)} ${it.amount.text()}" },
                onSelect = { index -> page.choose { shown -> shown.copy(month = months[index].month.takeIf { it != shown.month }) } },
            )
        }
        detail.trend?.takeIf { it.direction == TrendDirection.RISING }?.let { trend ->
            gap("trend-gap")
            rows(
                listOf(
                    RowUi(
                        key = "trend",
                        title = trendPlateTitle(trend.direction, trend.streakMonths).orEmpty(),
                        subtitle = "${nearAmount(trend.slopePerMonth, AmountSign.Explicit)} в месяц · почему выросло",
                        chevron = true,
                        onClick = { navigator.openReport(IosReport(IosReportKind.Why, id)) },
                    ),
                ),
            )
        }
        val parts = detail.subcategories.filterNot { it.isParentItself && it.operationCount == 0 }
        if (parts.any { !it.isParentItself }) {
            val most = parts.maxOf { it.amount.amountMinor }.coerceAtLeast(1).toFloat()
            header("parts", "Подкатегории")
            rows(
                parts.map { part ->
                    RowUi(
                        key = "part-${part.categoryId.value}",
                        title = if (part.isParentItself) "Без подкатегории" else data.refs.categoryName(part.categoryId),
                        amount = part.amount.text(),
                        sign = data.refs.sign(part.categoryId),
                        fraction = part.amount.amountMinor / most,
                        picked = report.pick == part.categoryId,
                        onClick = { page.choose { it.copy(filter = it.filter.toggle(part.categoryId, data.period)) } },
                    )
                },
            )
        }
        val pick = report.pick
        if (pick != null) {
            val name = if (pick == category) "Без подкатегории" else data.refs.categoryName(pick)
            header("picked", name, signedFlowsText(report.ops.flows, data.book.mainCurrency))
        }
        operations(report.ops, data, navigator) { flow -> data.refs.categoryName(flow.categoryId).takeIf { flow.categoryId != (pick ?: category) } }
    }
}

private fun categoryHero(data: ReportData<CategoryReport>, detail: CategoryDetail, month: YearMonth?): ReportItem {
    val usual = detail.average3?.let { "обычно за месяц ${nearAmount(it)}" }
    if (month == null || data.period == AnalyticsPeriod.Month(month)) return ReportItem.Hero("Потрачено ${spanText(detail.clip)}", detail.amount.text(), listOfNotNull(usual))
    val amount = detail.months.first { it.month == month }.amount
    return ReportItem.Hero(monthLabel(month, data.period.lastMonth), amount.text(), listOfNotNull(usual))
}

/** The operations by day, as in the feed. [place] — the envelope of one when the title of the screen does not say it. */
internal fun ReportLines.operations(selection: FlowSelection, data: ReportData<*>, navigator: IosAnalyticsNavigator, place: (AnalyticsFlow) -> String?) {
    if (selection.count == 0) {
        +ReportItem.Note("no-operations", "Операций нет")
        return
    }
    groupByDay(selection.flows).forEach { (date, flows) ->
        header("day-$date", RuDates.dayHeader(date, data.today), signedFlowsText(flows, data.book.mainCurrency))
        operationRows(flows, data.refs, data.book.mainCurrency, navigator, place)
    }
}

internal fun ReportLines.operationRows(flows: List<AnalyticsFlow>, refs: AnalyticsRefs, main: CurrencyCode, navigator: IosAnalyticsNavigator, place: (AnalyticsFlow) -> String?) =
    flows.forEachIndexed { index, flow ->
        val name = refs.payeeName(flow.payeeId) ?: flow.comment?.takeIf { it.isNotBlank() }
        val category = refs.categoryName(flow.categoryId)
        val incoming = flow.type == FlowType.REFUND || flow.type == FlowType.INCOME
        val sign = if (incoming) AmountSign.Plus else AmountSign.Minus
        val row = RowUi(
            key = "op-${flow.operationId.value}",
            title = name ?: category,
            subtitle = listOfNotNull(
                place(flow).takeIf { name != null },
                "возврат".takeIf { flow.type == FlowType.REFUND },
                refs.accountName(flow.accountId),
            ).joinToString(" · "),
            amount = formatAmount(flow.original, sign),
            second = if (flow.original.currency == main) null else "≈\u00A0" + formatAmount(flow.amount, sign),
            sign = refs.sign(flow.categoryId),
            titleTone = if (name == null && flow.categoryId == CategoryId.UNCATEGORIZED) RowTone.Todo else RowTone.Plain,
            amountTone = if (incoming) RowTone.Income else RowTone.Plain,
            onClick = { navigator.openOperation(flow.operationId.value.toString()) },
        )
        +ReportItem.Operation(row, RowPlace.of(index, flows.size))
    }
