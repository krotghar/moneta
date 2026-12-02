package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedAllocation
import app.moneytracker.imports.zenmoney.model.MappedDetails
import app.moneytracker.imports.zenmoney.model.MappedOperation
import app.moneytracker.imports.zenmoney.model.SkipReason
import app.moneytracker.imports.zenmoney.model.StaleAllocation
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minusMonth
import kotlinx.datetime.plusMonth
import kotlin.time.Instant

private const val TOTAL_ROW_TAG = "00000000-0000-0000-0000-000000000000"

internal class BudgetMappingResult(
    val allocations: List<MappedAllocation>,
    val stale: List<StaleAllocation>,
)

/** What the lead-in spending of a plan is counted from; the same rules as envelope activity in `core:budget`. */
internal class BudgetSpending(
    val operations: List<MappedOperation>,
    val budgetAccountIds: Set<String>,
    val accountCurrency: Map<String, CurrencyCode>,
    val expenseCategoryZenIds: Set<String>,
)

/**
 * Only what the user entered (`outcome`) is moved; planned amounts and income are not.
 * A zero `outcome` is kept as a zero allocation so that a repeated import can clear what it brought earlier.
 *
 * With `monthStartDay` d > 15 Zenmoney keeps the plan of the period d.M – (d−1).M+1 under `date = M`, and most of
 * the period lies in M+1, so the row goes there. With d ≤ 15 the row stays in M. The key is built from our month:
 * without the shift it is the old key, and with it an allocation written by an earlier version keeps its key for
 * its category and month.
 */
internal fun mapBudgets(
    diff: ZenmoneyDiff,
    mainCurrency: CurrencyCode?,
    firstOperationDate: LocalDate?,
    categoryZenIds: Set<String>,
    spending: BudgetSpending,
    notes: MappingNotes,
): BudgetMappingResult {
    val startDay = budgetMonthStartDay(diff)
    val firstMonth = firstOperationDate?.let { YearMonth(it.year, it.month) }
    val enteredByOldKey = if (startDay == null || mainCurrency == null) emptyMap() else enteredByKey(diff, mainCurrency)
    val leadIns = if (startDay == null || mainCurrency == null) {
        emptyMap()
    } else {
        leadInsOf(diff, spending, startDay, mainCurrency)
    }
    val result = mutableListOf<MappedAllocation>()
    for (budget in diff.budget) {
        val tag = budget.tag
        val date = runCatching { LocalDate.parse(budget.date) }.getOrNull()
        val currency = mainCurrency
        if (tag == null) {
            notes.skip(EntityKind.ALLOCATION, SkipReason.BUDGET_NO_CATEGORY)
            continue
        }
        if (tag == TOTAL_ROW_TAG) {
            notes.skip(EntityKind.ALLOCATION, SkipReason.BUDGET_TOTAL_ROW)
            continue
        }
        if (date == null) {
            notes.skip(EntityKind.ALLOCATION, SkipReason.UNSUPPORTED_SHAPE)
            continue
        }
        if (currency == null) {
            notes.skip(EntityKind.ALLOCATION, SkipReason.UNKNOWN_INSTRUMENT)
            continue
        }
        val outcome = budget.outcome.toMinorOrNull(currency)
        val income = budget.income.toMinorOrNull(currency)
        if (outcome == null || income == null) {
            notes.skip(EntityKind.ALLOCATION, SkipReason.INVALID_AMOUNT)
            continue
        }
        val zeroSkipReason = when {
            outcome.minor != 0L -> null
            income.minor != 0L -> SkipReason.BUDGET_INCOME_NOT_MOVED
            else -> SkipReason.BUDGET_ZERO
        }
        val zenMonth = YearMonth(date.year, date.month)
        val month = if (startDay == null) zenMonth else zenMonth.plusMonth()
        if (firstMonth != null && month < firstMonth) {
            notes.skip(EntityKind.ALLOCATION, zeroSkipReason ?: SkipReason.BUDGET_BEFORE_HISTORY)
            continue
        }
        if (tag !in categoryZenIds) {
            notes.skip(EntityKind.ALLOCATION, zeroSkipReason ?: SkipReason.BUDGET_NO_CATEGORY)
            continue
        }
        if (outcome.rounded && zeroSkipReason == null) notes.roundedAmounts++
        val externalId = if (startDay == null) "$tag|${budget.date}" else "$tag|${month.firstDay}"
        val leadIn = if (zeroSkipReason == null) leadIns[tag to month.minusMonth()] else null
        result += MappedAllocation(
            categoryZenId = tag,
            month = month,
            amount = Money(outcome.minor, currency),
            externalId = externalId,
            zenChanged = Instant.fromEpochSeconds(budget.changed),
            zeroSkipReason = zeroSkipReason,
            leadInSpendMinor = leadIn?.spendMinor?.coerceAtLeast(0) ?: 0,
            leadInChanged = leadIn?.changed,
            unshiftedAmount = enteredByOldKey[externalId],
        )
    }
    val mappedKeys = result.map { it.externalId }.toSet()
    val stale = enteredByOldKey
        .filter { (key, amount) -> !amount.isZero && key !in mappedKeys }
        .map { (key, amount) -> StaleAllocation(key, amount) }
    return BudgetMappingResult(result, stale)
}

/** `User.monthStartDay` of the owner when the budget period does not start on the 1st, otherwise null. */
private fun budgetMonthStartDay(diff: ZenmoneyDiff): Int? {
    val owner = diff.user.firstOrNull { it.parent == null } ?: return null
    return owner.monthStartDay?.takeIf { it in 16..31 }
}

/** What an import without the month shift wrote under each key: the entered `outcome` of the row with that date. */
private fun enteredByKey(diff: ZenmoneyDiff, currency: CurrencyCode): Map<String, Money> =
    diff.budget.mapNotNull { budget ->
        val tag = budget.tag ?: return@mapNotNull null
        if (tag == TOTAL_ROW_TAG) return@mapNotNull null
        val outcome = budget.outcome.toMinorOrNull(currency) ?: return@mapNotNull null
        "$tag|${budget.date}" to Money(outcome.minor, currency)
    }.toMap()

private class LeadIn {
    var spendMinor = 0L
    var changed: Instant? = null
}

/**
 * Per category and month M: net spending from day [startDay] of M to its end and the latest change of the
 * operations there, deleted ones included. Expenses and transfers from a budget account to a tracking one count,
 * refunds (an income with an expense category) are taken back, as in envelope activity of `core:budget`. Only
 * amounts in [currency] are counted: an operation in another currency is left out, a transfer counts by the side
 * in [currency].
 */
private fun leadInsOf(
    diff: ZenmoneyDiff,
    spending: BudgetSpending,
    startDay: Int,
    currency: CurrencyCode,
): Map<Pair<String, YearMonth>, LeadIn> {
    val result = HashMap<Pair<String, YearMonth>, LeadIn>()
    fun leadInOf(categoryZenId: String, date: LocalDate): LeadIn? =
        if (date.day < startDay) null else result.getOrPut(categoryZenId to YearMonth(date.year, date.month)) { LeadIn() }
    fun inBudget(accountZenId: String) = accountZenId in spending.budgetAccountIds
    fun inCurrency(accountZenId: String) = spending.accountCurrency[accountZenId] == currency

    for (operation in spending.operations) {
        when (val details = operation.details) {
            is MappedDetails.Expense -> {
                val category = details.categoryZenId ?: continue
                if (!inBudget(details.accountZenId) || !inCurrency(details.accountZenId)) continue
                leadInOf(category, operation.date)?.let { it.spendMinor += details.amountMinor }
            }
            is MappedDetails.Income -> {
                val category = details.categoryZenId ?: continue
                if (category !in spending.expenseCategoryZenIds) continue
                if (!inBudget(details.accountZenId) || !inCurrency(details.accountZenId)) continue
                leadInOf(category, operation.date)?.let { it.spendMinor -= details.amountMinor }
            }
            is MappedDetails.Transfer -> {
                val category = details.categoryZenId ?: continue
                if (!inBudget(details.fromAccountZenId) || inBudget(details.toAccountZenId)) continue
                val amount = when {
                    inCurrency(details.fromAccountZenId) -> details.fromAmountMinor
                    inCurrency(details.toAccountZenId) -> details.toAmountMinor
                    else -> continue
                }
                leadInOf(category, operation.date)?.let { it.spendMinor += amount }
            }
            is MappedDetails.Debt -> Unit
        }
    }
    for (transaction in diff.transaction) {
        val category = transaction.tag?.firstOrNull() ?: continue
        val date = runCatching { LocalDate.parse(transaction.date) }.getOrNull() ?: continue
        val leadIn = leadInOf(category, date) ?: continue
        val changed = Instant.fromEpochSeconds(transaction.changed)
        if (leadIn.changed.let { it == null || it < changed }) leadIn.changed = changed
    }
    return result
}
