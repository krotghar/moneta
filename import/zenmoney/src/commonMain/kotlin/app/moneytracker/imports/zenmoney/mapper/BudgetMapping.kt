package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedAllocation
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.time.Instant

private const val TOTAL_ROW_TAG = "00000000-0000-0000-0000-000000000000"

/**
 * Only what the user entered (`outcome`) is moved; planned amounts and income are not.
 * A zero `outcome` is kept as a zero allocation so that a repeated import can clear what it brought earlier.
 */
internal fun mapBudgets(
    diff: ZenmoneyDiff,
    mainCurrency: CurrencyCode?,
    firstOperationDate: LocalDate?,
    categoryZenIds: Set<String>,
    notes: MappingNotes,
): List<MappedAllocation> {
    val firstMonth = firstOperationDate?.let { YearMonth(it.year, it.month) }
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
        val month = YearMonth(date.year, date.month)
        if (firstMonth != null && month < firstMonth) {
            notes.skip(EntityKind.ALLOCATION, zeroSkipReason ?: SkipReason.BUDGET_BEFORE_HISTORY)
            continue
        }
        if (tag !in categoryZenIds) {
            notes.skip(EntityKind.ALLOCATION, zeroSkipReason ?: SkipReason.BUDGET_NO_CATEGORY)
            continue
        }
        if (outcome.rounded && zeroSkipReason == null) notes.roundedAmounts++
        result += MappedAllocation(
            categoryZenId = tag,
            month = month,
            amount = Money(outcome.minor, currency),
            externalId = "$tag|${budget.date}",
            zenChanged = Instant.fromEpochSeconds(budget.changed),
            zeroSkipReason = zeroSkipReason,
        )
    }
    return result
}
