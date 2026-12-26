package app.moneta.feature.operations.recurring.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.feature.operations.entry.logic.AmountExpression
import kotlinx.datetime.LocalDate

/**
 * What an edit of a stored rule writes: [mine] laid over the rule as it is now ([current]). Only what differs from the
 * form as it was opened ([opened]) is taken from [mine], so that what the family changed meanwhile is not undone. The
 * accounts and the amounts go together; the category and the payee each on its own; the comment; the schedule with
 * `trackFrom`.
 *
 * @throws DomainException.Conflict if the family changed the kind of the rule and [mine] has other fields of the old one.
 */
internal fun mergedInput(
    mine: RecurringFormState,
    opened: RecurringFormState,
    current: RecurringOperation,
    accounts: List<Account>,
    hasHandled: Boolean,
    today: LocalDate,
): RuleResult {
    val theirs = RecurringFormState.fromRule(current, accounts)

    fun value(state: RecurringFormState, amount: AmountExpression): Any {
        val account = accounts.firstOrNull { it.id == state.accountId }
        return amount.evaluate(account?.let { CurrencyMinorUnits.of(it.currency) } ?: 2)
    }
    val kindChanged = mine.kind != opened.kind
    val moneyChanged = kindChanged || mine.accountId != opened.accountId || mine.toAccountId != opened.toAccountId ||
        value(mine, mine.amount) != value(opened, opened.amount) || value(mine, mine.toAmount) != value(opened, opened.toAmount)
    val categoryChanged = kindChanged || mine.categoryId != opened.categoryId
    val payeeChanged = kindChanged || mine.payeeId != opened.payeeId
    val detailsChanged = moneyChanged || categoryChanged || payeeChanged
    if (detailsChanged && !kindChanged && theirs.kind != opened.kind) {
        throw DomainException.Conflict("The kind of the rule was changed")
    }
    val commentChanged = mine.comment != opened.comment
    val scheduleChanged = mine.rule() != opened.rule()

    var merged = theirs
    if (kindChanged) merged = merged.copy(kind = mine.kind, debt = mine.debt)
    if (moneyChanged) {
        merged = merged.copy(accountId = mine.accountId, toAccountId = mine.toAccountId, amount = mine.amount, toAmount = mine.toAmount)
    }
    if (categoryChanged) merged = merged.copy(categoryId = mine.categoryId)
    if (payeeChanged) merged = merged.copy(payeeId = mine.payeeId)
    if (commentChanged) merged = merged.copy(comment = mine.comment)
    if (scheduleChanged) {
        merged = merged.copy(
            interval = mine.interval,
            step = mine.step,
            calendarMonth = mine.calendarMonth,
            dayStep = mine.dayStep,
            weekdays = mine.weekdays,
            monthDay = mine.monthDay,
            startDate = mine.startDate,
            ending = mine.ending,
            endDate = mine.endDate,
            count = mine.count,
        )
    }
    val result = merged.toInput(accounts, current, hasHandled, today)
    if (result !is RuleResult.Valid) return result
    // A group that was not touched is written as it is stored, with what the form does not show.
    val input = result.input
    return RuleResult.Valid(
        RecurringOperationInput(
            details = if (detailsChanged) input.details else current.details,
            comment = if (commentChanged) input.comment else current.comment,
            rule = if (scheduleChanged) input.rule else current.rule,
            trackFrom = if (scheduleChanged) input.trackFrom else current.trackFrom,
        ),
    )
}
