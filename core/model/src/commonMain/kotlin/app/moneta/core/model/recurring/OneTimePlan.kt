package app.moneta.core.model.recurring

import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import kotlinx.datetime.LocalDate

/**
 * An operation entered for a date after today is kept as a rule that happens once (7.6): until «Провести» it is not
 * an operation, so balances, the budget and the analytics do not see it, and after its date it waits in the feed.
 * Rules keep no tags and no original amount, so both are dropped.
 */
object OneTimePlan {
    fun rule(date: LocalDate): RecurrenceRule = RecurrenceRule(date, null, PeriodUnit.DAY, 1, count = 1)

    fun input(operation: OperationInput): RecurringOperationInput =
        RecurringOperationInput(operation.details.withoutOriginal(), operation.comment, rule(operation.date))
}

/** A rule made by [OneTimePlan]: it is not shown among the recurring ones. */
val RecurrenceRule.isOneTime: Boolean get() = count == 1

val RecurringOperation.isOneTime: Boolean get() = rule.isOneTime

private fun OperationDetails.withoutOriginal(): OperationDetails = when (this) {
    is OperationDetails.Expense -> copy(original = null, conversionSource = null)
    is OperationDetails.Income -> copy(original = null, conversionSource = null)
    is OperationDetails.Transfer, is OperationDetails.Debt -> this
}
