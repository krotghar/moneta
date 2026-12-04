package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPatternKey
import kotlinx.datetime.LocalDate

enum class RecurrencePeriod { WEEK, MONTH, YEAR }

/** [patterns] — active and not hidden, the costliest per year first; [hidden] — active ones the user marked "not recurring". */
data class RecurringReport(
    val patterns: List<RecurringPattern>,
    val hidden: List<RecurringPattern>,
    val historyStart: LocalDate?,
)

/**
 * A group of expenses with one category, comment and currency, repeating at a steady period with similar amounts.
 * Only recognition: nothing is created; [prefill] is what the form "make it recurring" starts from.
 */
data class RecurringPattern(
    val key: RecurringPatternKey,
    /** `null` — without a category. */
    val categoryId: CategoryId?,
    val comment: String?,
    val accountId: AccountId,
    val payeeId: PayeeId?,
    val period: RecurrencePeriod,
    /** The median of the last three payments, in the currency of the operations. */
    val typicalAmount: Money,
    val lastAmount: Money,
    /** Day of month; for a week — ISO day of week; for a year — day of year. */
    val typicalDay: Int,
    /** In the main currency at today's rate; `null` without a rate. */
    val annualCost: Money?,
    val priceChange: PriceChange?,
    /** At least three different amounts among the last three payments. */
    val amountVaries: Boolean,
    val firstDate: LocalDate,
    val lastDate: LocalDate,
    val occurrences: List<RecurringOccurrence>,
    val ruleId: RecurringOperationId?,
    /** Already covered by a recurring rule. */
    val isRegular: Boolean,
    val prefill: RecurringOperationInput,
    /** The last payment is not older than two periods; stale patterns still mark their payments as detected. */
    val isActive: Boolean,
    /** Told apart from other payees of the same category and comment; otherwise [payeeId] is just of the last payment. */
    val byPayee: Boolean,
)

data class PriceChange(val previous: Money, val current: Money, val ratio: Double, val since: LocalDate)

data class RecurringOccurrence(val operationId: OperationId, val date: LocalDate, val amount: Money)

fun AnalyticsBook.recurring(): RecurringReport {
    val active = patterns.filter { it.isActive && it.key !in input.hiddenPatterns }
    val hidden = patterns.filter { it.isActive && it.key in input.hiddenPatterns }
    return RecurringReport(
        patterns = active.sortedByDescending { it.annualCost?.amountMinor ?: Long.MIN_VALUE },
        hidden = hidden,
        historyStart = historyStart,
    )
}

/** The summary line of the recurring block. */
data class RecurringSummary(val count: Int, val notRegular: Int, val notRegularAnnualCost: Money, val priceIncreased: Int)

internal fun AnalyticsBook.recurringSummary(): RecurringSummary {
    val active = recurring().patterns
    val notRegular = active.filter { !it.isRegular }
    return RecurringSummary(
        count = active.size,
        notRegular = notRegular.size,
        notRegularAnnualCost = money(notRegular.sumOf { it.annualCost?.amountMinor ?: 0L }),
        priceIncreased = active.count { it.priceChange != null },
    )
}
