package app.moneta.feature.operations.table.logic

import app.moneta.core.designsystem.text.Words
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.categoryId
import app.moneta.feature.operations.feed.FeedSums

/** The line at the month: what is found, without what is only planned. Transfers count in [count] but not in [amounts]. */
internal data class TableTotals(val count: Int, val amounts: String?) {
    companion object {
        fun of(rows: List<TableRow>, refs: TableRefs): TableTotals {
            val happened = rows.mapNotNull { row -> row.operation.takeIf { !row.planned } }
            return TableTotals(happened.size, refs.sums.filterTotal(happened, refs.names.accounts))
        }
    }
}

/** What the card column shows while nothing is chosen. A sum is `null` when nothing makes it up. */
internal data class MonthSummary(
    val income: FeedSums.Total?,
    val expense: FeedSums.Total?,
    val difference: FeedSums.Total?,
    /** The largest spending first. */
    val top: List<Line>,
) {
    /** [categoryId] `null` — without a category. */
    data class Line(val categoryId: CategoryId?, val name: String, val total: FeedSums.Total)

    companion object {
        fun of(operations: List<Operation>, refs: TableRefs, limit: Int): MonthSummary {
            val flows = operations.filter { it.date <= refs.today }
                .mapNotNull { operation -> refs.sums.moneyFlow(operation, refs.names.accounts)?.let { operation.details.categoryId() to it } }
            val income = refs.sums.total(flows.map { it.second }.filter { it.income })
            val spending = flows.filter { !it.second.income }
            val expense = refs.sums.total(spending.map { it.second })
            val top = spending.groupBy({ it.first }, { it.second })
                .mapNotNull { (id, own) ->
                    refs.sums.total(own)?.let { Line(id, id?.let(refs.names.categories::get)?.name ?: Words.NO_CATEGORY, it) }
                }
                .sortedByDescending { it.total.money.amountMinor }
                .take(limit)
            return MonthSummary(income, expense, difference(income, expense), top)
        }

        private fun difference(income: FeedSums.Total?, expense: FeedSums.Total?): FeedSums.Total? {
            val currency = (income ?: expense)?.money?.currency ?: return null
            if (income != null && expense != null && expense.money.currency != currency) return null
            return FeedSums.Total(
                Money((income?.money?.amountMinor ?: 0) - (expense?.money?.amountMinor ?: 0), currency),
                approximate = income?.approximate == true || expense?.approximate == true,
            )
        }
    }
}
