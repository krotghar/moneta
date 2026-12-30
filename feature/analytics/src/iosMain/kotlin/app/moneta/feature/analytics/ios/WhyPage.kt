package app.moneta.feature.analytics.ios

import app.moneta.core.analytics.AnalyticsFlowFilter
import app.moneta.core.analytics.FlowSelection
import app.moneta.core.analytics.flows
import app.moneta.core.analytics.report.ComparisonBase
import app.moneta.core.analytics.report.WhyReport
import app.moneta.core.analytics.report.why
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.analytics.ui.number
import app.moneta.feature.analytics.ui.oneDecimal
import app.moneta.feature.analytics.ui.payeeName
import app.moneta.feature.analytics.ui.signedFlowsText
import app.moneta.feature.analytics.ui.text
import app.moneta.feature.analytics.ui.whyVerdict
import org.koin.core.Koin
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

private const val SHOWN_PAYEES = 6

/** What the operations of the report were narrowed to by a touch. */
private sealed interface WhyPick {
    data class Part(val id: CategoryId) : WhyPick
    data class Payee(val id: PayeeId) : WhyPick
}

private class WhyData(val report: WhyReport?, val operations: FlowSelection?)

/** Why a category costs more: more often or dearer, in which subcategories and with whom. */
internal fun whyPage(koin: Koin, id: String, base: ComparisonBase, navigator: IosAnalyticsNavigator): IosReportScreen {
    val category = CategoryId(Uuid.parse(id))
    return ReportPage<WhyPick?, WhyData>(
        koin, null, navigator,
        { book, period, pick ->
            val filter = when (pick) {
                null -> null
                is WhyPick.Part -> AnalyticsFlowFilter(period, categoryId = pick.id, includeSubcategories = false)
                is WhyPick.Payee -> AnalyticsFlowFilter(period, categoryId = category, payeeId = pick.id)
            }
            WhyData(book.why(category, period, base), filter?.let(book::flows))
        },
        onPeriod = { _, _ -> null },
    ) { data, pick, page ->
        val refs = data.refs
        val report = data.report.report
        if (report == null) {
            +ReportItem.Empty("short", "calendar", "За этот период данных нет")
            return@ReportPage
        }
        val average = base == ComparisonBase.AVERAGE_3
        +ReportItem.Hero(
            refs.categoryName(category),
            report.delta.diff.difference(average),
            listOf(againstText(base, report.clip, data.today), "${report.delta.base.number()} → ${report.delta.current.text()}"),
        )
        val verdict = whyVerdict(report.frequencyEffect, report.ticketEffect, (report.countCurrent - report.countBase).roundToInt())
        header("often", verdict.head.removeSuffix(":"))
        rows(
            listOfNotNull(
                RowUi("count", "Операций", "${countText(report.countBase)} → ${report.countCurrent}"),
                RowUi("ticket", "Средний чек", "${report.ticketBase?.number() ?: "—"} → ${report.ticketCurrent?.text() ?: "—"}"),
            ),
        )
        +ReportItem.Note("verdict", verdict.text.replaceFirstChar { it.uppercase() }.replace("≈ ", "≈\u00A0"))
        fun toggle(value: WhyPick) = { page.choose { if (it == value) null else value } }
        if (report.subcategories.any { !it.isParentItself }) {
            header("parts", "По подкатегориям")
            rows(
                report.subcategories.map { part ->
                    val delta = part.delta
                    RowUi(
                        key = "part-${part.categoryId.value}",
                        title = if (part.isParentItself) "Без подкатегории" else refs.categoryName(part.categoryId),
                        amount = delta?.diff?.difference(average) ?: part.amount.text(),
                        subtitle = delta?.let { "${it.base.number()} → ${it.current.number()}" },
                        sign = refs.sign(part.categoryId),
                        picked = pick == WhyPick.Part(part.categoryId),
                        onClick = toggle(WhyPick.Part(part.categoryId)),
                    )
                },
            )
        }
        if (report.payees.isNotEmpty()) {
            header("payees", "Где тратили")
            rows(
                report.payees.take(SHOWN_PAYEES).map { payee ->
                    RowUi(
                        key = "payee-${payee.payeeId.value}",
                        title = payeeName(payee.payeeId, refs),
                        amount = payee.delta.diff.difference(average),
                        subtitle = if (payee.delta.isNew) "новое место" else "${payee.delta.base.number()} → ${payee.delta.current.number()}",
                        sign = payeeSign,
                        picked = pick == WhyPick.Payee(payee.payeeId),
                        onClick = toggle(WhyPick.Payee(payee.payeeId)),
                    )
                },
            )
        }
        val operations = data.report.operations ?: return@ReportPage
        val name = when (pick) {
            is WhyPick.Part -> if (pick.id == category) "Без подкатегории" else refs.categoryName(pick.id)
            is WhyPick.Payee -> payeeName(pick.id, refs)
            null -> return@ReportPage
        }
        header("picked", name, signedFlowsText(operations.flows, data.book.mainCurrency))
        operations(operations, data, navigator) { flow -> refs.categoryName(flow.categoryId).takeIf { pick is WhyPick.Payee } }
    }
}

/** «10», «10,3» for an average. */
private fun countText(value: Double): String = oneDecimal(value).removeSuffix(",0")
