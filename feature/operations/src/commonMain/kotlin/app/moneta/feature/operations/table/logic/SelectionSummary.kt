package app.moneta.feature.operations.table.logic

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.feature.operations.feed.FeedSums
import app.moneta.feature.operations.feed.MoneyFlow

/** What the marked rows come to. Occurrences are only counted: nothing of them has happened. */
internal data class SelectionSummary(
    val count: Int,
    val planned: Int,
    /** «−80 500 ֏ · +5 000 ֏» in the main currency; `null` when nothing counts. */
    val total: String?,
    /** Spending, income and transfers, each currency on its own, not converted. */
    val flows: List<Flow>,
    /** «Всего ≈ …» of spending and income when there are several currencies. */
    val converted: String?,
    /** By category, the largest first. */
    val lines: List<Line>,
) {
    enum class Kind { Expense, Income, Transfer }

    data class Flow(val kind: Kind, val amount: Money)

    /** [total] is in the main currency; `null` without a rate. */
    data class Line(val name: String, val kind: Kind, val count: Int, val total: FeedSums.Total?)

    companion object {
        const val TRANSFERS = "Переводы"

        fun of(rows: List<TableRow>, refs: TableRefs): SelectionSummary {
            val marked = rows.mapNotNull { row -> row.operation?.let { row } }
            val entries = marked.map { row ->
                val details = row.operation!!.details
                val flow = refs.sums.moneyFlow(row.operation, refs.names.accounts)
                val kind = when {
                    details is OperationDetails.Transfer -> Kind.Transfer
                    flow?.income == true -> Kind.Income
                    else -> Kind.Expense
                }
                Entry(row, kind, flow ?: MoneyFlow(row.amount, row.date, income = false))
            }
            val money = entries.filter { it.kind != Kind.Transfer }.map { it.flow }
            val spent = refs.sums.total(money.filter { !it.income })?.let { refs.sums.text(it, AmountSign.Minus) }
            val received = refs.sums.total(money.filter { it.income })?.let { refs.sums.text(it, AmountSign.Plus) }
            val currencies = entries.mapTo(mutableSetOf<CurrencyCode>()) { it.flow.money.currency }
            return SelectionSummary(
                count = rows.size,
                planned = rows.size - marked.size,
                total = listOfNotNull(spent, received).joinToString(" · ").ifEmpty { null },
                flows = entries.groupBy { it.kind to it.flow.money.currency }
                    .map { (key, own) -> Flow(key.first, Money(own.sumOf { it.flow.money.amountMinor }, key.second)) }
                    .sortedWith(compareBy<Flow> { it.kind.ordinal }.thenByDescending { it.amount.amountMinor }),
                converted = refs.sums.total(money.map { if (it.income) it else it.copy(money = Money(-it.money.amountMinor, it.money.currency)) })
                    ?.takeIf { currencies.size > 1 }
                    ?.let { refs.sums.text(it, AmountSign.Auto) },
                lines = entries.groupBy { (if (it.kind == Kind.Transfer) TRANSFERS else it.row.category) to it.kind }
                    .map { (key, own) -> Line(key.first, key.second, own.size, refs.sums.total(own.map { it.flow })) }
                    .sortedByDescending { it.total?.money?.amountMinor ?: 0 },
            )
        }

        private class Entry(val row: TableRow, val kind: Kind, val flow: MoneyFlow)
    }
}
