package app.moneytracker.core.analytics.report

import app.moneytracker.core.analytics.AnalyticsBook
import app.moneytracker.core.analytics.AnalyticsFlow
import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.analytics.FlowType
import app.moneytracker.core.analytics.PeriodClip
import app.moneytracker.core.analytics.clip
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.yearMonth

enum class TopKind { EXPENSES, INCOMES }

/**
 * [total] is every expense of the period (net of refunds) or every income that is not money brought back from savings,
 * also when recurring operations are left out of [rows]; [topSum] is the sum of [rows].
 */
data class TopReport(val clip: PeriodClip, val total: Money, val topSum: Money, val rows: List<TopOperation>)

data class TopOperation(val rank: Int, val flow: AnalyticsFlow, val share: Double?)

fun AnalyticsBook.top(
    period: AnalyticsPeriod,
    kind: TopKind = TopKind.EXPENSES,
    excludeRecurring: Boolean = false,
    limit: Int = 10,
): TopReport {
    val clip = period.clip(today)
    val wanted = ArrayList<AnalyticsFlow>()
    for (month in monthRange(period.from.yearMonth, clip.through.yearMonth)) {
        for (flow in byMonth[month]?.flows.orEmpty()) {
            if (flow.date < period.from || flow.date > clip.through) continue
            val matches = when (kind) {
                TopKind.EXPENSES -> flow.type == FlowType.EXPENSE
                TopKind.INCOMES -> flow.type == FlowType.INCOME && !flow.isSavingsTransfer
            }
            if (matches) wanted += flow
        }
    }
    val total = when (kind) {
        TopKind.EXPENSES -> periodSpend(period, null).values.sum()
        TopKind.INCOMES -> wanted.sumOf { it.amount.amountMinor }
    }
    val chosen = wanted
        .filter { !excludeRecurring || it.recurring == null }
        .sortedWith(
            compareByDescending<AnalyticsFlow> { it.amount.amountMinor }
                .thenByDescending { it.date }
                .thenBy { it.operationId.value.toString() },
        )
        .take(limit)
    val rows = chosen.mapIndexed { index, flow ->
        TopOperation(index + 1, flow, if (total > 0) flow.amount.amountMinor.toDouble() / total else null)
    }
    return TopReport(clip, money(total), money(chosen.sumOf { it.amount.amountMinor }), rows)
}
