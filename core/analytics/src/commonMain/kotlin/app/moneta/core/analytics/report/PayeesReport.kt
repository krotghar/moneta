package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsFlow
import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.analytics.FlowSelection
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.PeriodClip
import app.moneta.core.analytics.baseThrough
import app.moneta.core.analytics.clip
import app.moneta.core.analytics.signedExpense
import app.moneta.core.model.money.Money
import app.moneta.core.model.payee.PayeeId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth

/** Rows: payees of the period by amount; [PayeeShare.payeeId] = null — the operations without a payee, always last. */
data class PayeesReport(
    val clip: PeriodClip,
    val kind: TopKind,
    /** The previous period is within the history: rows carry a delta. */
    val baseAvailable: Boolean,
    /** Net expenses (refunds subtract) or incomes without money back from savings, of the whole period. */
    val total: Money,
    val rows: List<PayeeShare>,
    /** EXPENSE flows (or INCOME flows) with a payee, and all of them — for «получатель указан у N из M». */
    val operationsWithPayee: Int,
    val operationCount: Int,
)

data class PayeeShare(
    val payeeId: PayeeId?,
    val amount: Money,
    val operationCount: Int,
    /** amount / operationCount; null when there are no operations or the amount is not positive. */
    val averageTicket: Money?,
    /** amount / total; 0 when the total is not positive. */
    val share: Double,
    /** Against the previous period up to the same day; null without that history. */
    val delta: Delta?,
)

private class PayeeSum(var amount: Long = 0L, var count: Int = 0)

private fun AnalyticsFlow.inPayeesReport(kind: TopKind): Boolean = when (kind) {
    TopKind.EXPENSES -> type == FlowType.EXPENSE || type == FlowType.REFUND
    TopKind.INCOMES -> type == FlowType.INCOME && !isSavingsTransfer
}

private fun AnalyticsFlow.payeeAmount(kind: TopKind): Long = when (kind) {
    TopKind.EXPENSES -> signedExpense()
    TopKind.INCOMES -> amount.amountMinor
}

private fun AnalyticsFlow.countsAsOperation(kind: TopKind): Boolean = when (kind) {
    TopKind.EXPENSES -> type == FlowType.EXPENSE
    TopKind.INCOMES -> true
}

private fun AnalyticsBook.payeeSums(
    from: LocalDate,
    through: LocalDate,
    kind: TopKind,
): Map<PayeeId?, PayeeSum> {
    val result = HashMap<PayeeId?, PayeeSum>()
    for (month in monthRange(from.yearMonth, through.yearMonth)) {
        for (flow in byMonth[month]?.flows.orEmpty()) {
            if (flow.date < from || flow.date > through || !flow.inPayeesReport(kind)) continue
            val sum = result.getOrPut(flow.payeeId) { PayeeSum() }
            sum.amount += flow.payeeAmount(kind)
            if (flow.countsAsOperation(kind)) sum.count++
        }
    }
    return result
}

fun AnalyticsBook.payees(period: AnalyticsPeriod, kind: TopKind = TopKind.EXPENSES): PayeesReport {
    val clip = period.clip(today)
    val current = payeeSums(period.from, clip.through, kind)
    val base = basePeriods(period, ComparisonBase.PREVIOUS)?.single()
    val baseSums = base?.let { payeeSums(it.from, baseThrough(it, clip), kind) }
    val total = current.values.sumOf { it.amount }
    val rows = current
        .filter { (_, sum) -> sum.amount != 0L || sum.count > 0 }
        .map { (id, sum) ->
            PayeeShare(
                payeeId = id,
                amount = money(sum.amount),
                operationCount = sum.count,
                averageTicket = if (sum.count > 0 && sum.amount > 0) money(roundDiv(sum.amount, sum.count)) else null,
                share = if (total > 0) sum.amount.toDouble() / total else 0.0,
                delta = baseSums?.let { delta(it[id]?.amount ?: 0L, sum.amount) },
            )
        }
        .sortedWith(
            compareBy<PayeeShare> { it.payeeId == null }
                .thenByDescending { it.amount.amountMinor }
                .thenByDescending { it.operationCount }
                .thenBy { it.payeeId.toString() },
        )
    return PayeesReport(
        clip = clip,
        kind = kind,
        baseAvailable = base != null,
        total = money(total),
        rows = rows,
        operationsWithPayee = current.filterKeys { it != null }.values.sumOf { it.count },
        operationCount = current.values.sumOf { it.count },
    )
}

/** The flows of one payee ([payeeId] = null — the ones without a payee) under the same selection as [payees], newest first. */
fun AnalyticsBook.payeeFlows(period: AnalyticsPeriod, kind: TopKind, payeeId: PayeeId?): FlowSelection {
    val through = period.clip(today).through
    val selected = flows.filter {
        it.date >= period.from && it.date <= through && it.inPayeesReport(kind) && it.payeeId == payeeId
    }.asReversed()
    val total = selected.sumOf { it.payeeAmount(kind) }
    return FlowSelection(selected, money(total), selected.size)
}
