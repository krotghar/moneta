package app.moneta.feature.budget.state

import app.moneta.core.budget.BreakdownLine
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
import kotlinx.datetime.YearMonth

/** Figures of an envelope, a group or the whole budget in one of the past months. */
data class PastFigures(
    val allocated: Money,
    /** Spending net of refunds. */
    val spent: Money,
    /** Spending alone, refunds not subtracted. */
    val spentGross: Money,
    /** Null before the budget start. */
    val available: Money?,
) {
    val isZero: Boolean get() = allocated.isZero && spent.isZero && spentGross.isZero && available?.isZero != false
}

data class PastMonth(
    val month: YearMonth,
    val hasSpending: Boolean,
    val envelopes: Map<CategoryId, PastFigures>,
    /** By top category, its own money and archived subcategories included. */
    val groups: Map<CategoryId, PastFigures>,
    val total: PastFigures,
)

internal fun pastMonth(month: BudgetMonth, categories: Map<CategoryId, Category>): PastMonth {
    val currency = month.mainCurrency
    val spending = HashSet<CategoryId>()
    fun figures(categoryId: CategoryId, allocated: Money, activity: List<BreakdownLine>, net: Money, available: Money?): PastFigures {
        val negative = activity.map { it.amount }.filter { it.amountMinor < 0 }
        if (negative.isNotEmpty()) spending += categoryId
        return PastFigures(allocated, -net, -negative.sum(currency), available)
    }
    val envelopes = when (month) {
        is BudgetMonth.Active -> month.envelopes.associate {
            it.categoryId to figures(it.categoryId, it.allocated.total, it.activity.lines, it.activity.total, it.available.total)
        }
        is BudgetMonth.BeforeStart -> month.envelopes.associate {
            it.categoryId to figures(it.categoryId, it.allocated.total, it.activity.lines, it.activity.total, null)
        }
    }
    val available = month is BudgetMonth.Active
    fun sumOf(members: Collection<PastFigures>) = PastFigures(
        allocated = members.map { it.allocated }.sum(currency),
        spent = members.map { it.spent }.sum(currency),
        spentGross = members.map { it.spentGross }.sum(currency),
        available = if (available) members.mapNotNull { it.available }.sum(currency) else null,
    )
    return PastMonth(
        month = month.month,
        hasSpending = spending.isNotEmpty(),
        envelopes = envelopes,
        groups = envelopes.entries
            .groupBy({ categories[it.key]?.parentId ?: it.key }, { it.value })
            .mapValues { sumOf(it.value) },
        total = sumOf(envelopes.values),
    )
}

/**
 * The average of [spentOf] over the months of [past] that are over and had any spending, rounded once to whole units,
 * half away from zero; a month without the envelope counts as zero. `null` when there is no such month.
 */
internal fun usualSpent(
    past: List<PastMonth>,
    currentMonth: YearMonth,
    currency: CurrencyCode,
    spentOf: (PastMonth) -> Money?,
): Money? {
    val counted = past.filter { it.month < currentMonth && it.hasSpending }
    if (counted.isEmpty()) return null
    val sum = counted.mapNotNull(spentOf).sum(currency).amountMinor
    var unit = 1L
    repeat(CurrencyMinorUnits.of(currency)) { unit *= 10 }
    val divisor = unit * counted.size
    val magnitude = (kotlin.math.abs(sum) * 2 + divisor) / (divisor * 2) * unit
    return Money(if (sum < 0) -magnitude else magnitude, currency)
}
