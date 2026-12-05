package app.moneta.core.budget

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

internal class CoverageMember(
    val categoryId: CategoryId,
    val name: String,
    val raw: Long,
    val wentNegative: LocalDate?,
)

internal object GroupCoverage {

    /**
     * The date after which the balance stayed negative until the end of the month, or null if it did not.
     * [start] is carryover plus allocated; allocations have no date and count from the first day.
     */
    fun wentNegative(month: YearMonth, start: Long, activity: List<BreakdownLine>): LocalDate? {
        var balance = start
        var candidate: LocalDate? = if (start < 0) month.firstDay else null
        activity.filterIsInstance<BreakdownLine.OperationLine>().sortedBy { it.date }.forEach { line ->
            val previous = balance
            balance += line.amount.amountMinor
            if (previous >= 0 && balance < 0) {
                candidate = line.date
            } else if (balance >= 0) {
                candidate = null
            }
        }
        return candidate
    }

    /** Coverage lines by category, for both the own envelope [poolId] and the covered children; they sum to zero. */
    fun cover(
        month: YearMonth,
        poolId: CategoryId,
        poolRaw: Long,
        children: List<CoverageMember>,
        currency: CurrencyCode,
    ): Map<CategoryId, List<BreakdownLine>> {
        if (poolRaw <= 0) return emptyMap()
        var left = poolRaw
        val result = LinkedHashMap<CategoryId, MutableList<BreakdownLine>>()
        val queue = children.filter { it.raw < 0 }.sortedWith(
            compareBy<CoverageMember, LocalDate?>(nullsLast()) { it.wentNegative }
                .thenBy { it.name.lowercase() }
                .thenBy { it.categoryId.value.toString() },
        )
        for (child in queue) {
            val x = minOf(-child.raw, left)
            if (x <= 0) continue
            result.getOrPut(child.categoryId) { mutableListOf() } +=
                BreakdownLine.CoveredFromGroupLine(child.categoryId, poolId, month, Money(x, currency))
            result.getOrPut(poolId) { mutableListOf() } +=
                BreakdownLine.CoveredChildLine(poolId, child.categoryId, month, Money(-x, currency))
            left -= x
        }
        return result
    }
}
