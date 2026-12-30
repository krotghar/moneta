package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.FlowSelection
import app.moneta.core.analytics.report.PayeeShare
import app.moneta.core.analytics.report.TopKind
import app.moneta.core.analytics.report.payeeFlows
import app.moneta.core.analytics.report.payees
import app.moneta.core.analytics.report.top
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.analytics.state.RuMonths
import app.moneta.feature.analytics.ui.TopParams
import app.moneta.feature.analytics.ui.noun
import app.moneta.feature.analytics.ui.operationsCount
import app.moneta.feature.analytics.ui.payeeName
import app.moneta.feature.analytics.ui.payeeRowSubtitle
import app.moneta.feature.analytics.ui.signedFlowsText
import app.moneta.feature.analytics.ui.text
import kotlin.uuid.Uuid
import org.koin.core.Koin

private const val TOP_LIMIT = 10
private val kinds = listOf("Расходы", "Доходы")

private fun nothingOf(kind: TopKind) = ReportItem.Empty("none", "chart.bar.fill", if (kind == TopKind.INCOMES) "Доходов нет" else "Расходов нет")

internal fun topPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, TopParams(), navigator, { book, period, params -> book.top(period, params.kind, params.excludeRecurring, TOP_LIMIT) },
) { data, params, page ->
    +ReportItem.Segments("kind", kinds, params.kind.ordinal) { index -> page.update { it.copy(kind = TopKind.entries[index]) } }
    +ReportItem.Switch("regular", "Без регулярных", params.excludeRecurring, RowPlace.Single) { on -> page.update { it.copy(excludeRecurring = on) } }
    gap("regular-gap")
    val flows = data.report.rows.map { it.flow }
    if (flows.isEmpty()) +nothingOf(params.kind)
    operationRows(flows, data.refs, data.book.mainCurrency, navigator) { flow -> RuMonths.day(flow.date) }
}

internal val payeeSign = SignUi("storefront.fill", CategoryColor.Graphite)
private val noPayeeSign = SignUi("questionmark.circle.fill", CategoryColor.Graphite)

internal fun payeesPage(koin: Koin, navigator: IosAnalyticsNavigator) = ReportPage(
    koin, TopKind.EXPENSES, navigator, { book, period, kind -> book.payees(period, kind) },
) { data, kind, page ->
    +ReportItem.Segments("kind", kinds, kind.ordinal) { index -> page.update { TopKind.entries[index] } }
    val rows = data.report.rows
    if (rows.isEmpty()) {
        +nothingOf(kind)
        return@ReportPage
    }
    val most = rows.maxOf { it.amount.amountMinor }.coerceAtLeast(1).toFloat()
    rows(
        rows.map { row ->
            RowUi(
                key = "payee-${row.payeeId?.value}",
                title = payeeName(row.payeeId, data.refs),
                amount = row.amount.text(),
                subtitle = payeeRowSubtitle(row),
                second = row.delta?.diff?.text(AmountSign.Explicit),
                secondName = "к прошлому ${data.period.noun().dative}",
                sign = if (row.payeeId == null) noPayeeSign else payeeSign,
                fraction = row.amount.amountMinor / most,
                chevron = true,
                onClick = { navigator.openReport(IosReport(IosReportKind.Payee, row.payeeId?.value?.toString(), incomes = kind == TopKind.INCOMES)) },
            )
        },
    )
}

private class PayeeData(val row: PayeeShare?, val operations: FlowSelection)

/** The operations of a payee in the month; [id] is `null` for the ones without a payee. */
internal fun payeePage(koin: Koin, id: String?, incomes: Boolean, navigator: IosAnalyticsNavigator): IosReportScreen {
    val payee = id?.let { PayeeId(Uuid.parse(it)) }
    val kind = if (incomes) TopKind.INCOMES else TopKind.EXPENSES
    return ReportPage(
        koin, Unit, navigator,
        { book, period, _ -> PayeeData(book.payees(period, kind).rows.firstOrNull { it.payeeId == payee }, book.payeeFlows(period, kind, payee)) },
        title = { payeeName(payee, it.refs) },
    ) { data, _, _ ->
        val report = data.report
        +ReportItem.Hero(
            "${if (incomes) "Получено" else "Потрачено"} ${spanText(data.clip)}",
            report.row?.amount?.text() ?: signedFlowsText(emptyList(), data.book.mainCurrency),
            listOfNotNull(report.row?.let { operationsCount(it.operationCount) }),
        )
        operations(report.operations, data, navigator) { flow -> data.refs.categoryName(flow.categoryId) }
    }
}
