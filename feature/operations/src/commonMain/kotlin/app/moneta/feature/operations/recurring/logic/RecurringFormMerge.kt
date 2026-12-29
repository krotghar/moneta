package app.moneta.feature.operations.recurring.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.feature.operations.entry.logic.AmountExpression
import kotlinx.datetime.LocalDate

/**
 * What an edit of a stored rule writes: [mine] laid over the rule as it is now ([current]), field by field. Only what
 * differs from the form as it was opened ([opened]) is taken from [mine], so that what the family changed meanwhile is
 * not undone.
 *
 * @throws DomainException.Conflict if the two edits cannot be put together: the family changed the kind, the currency of
 * an account, the unit or the ending of the schedule, and [mine] has other fields that depend on the old one.
 */
internal fun mergedInput(
    mine: RecurringFormState,
    opened: RecurringFormState,
    current: RecurringOperation,
    accounts: List<Account>,
    handled: Set<OccurrenceKey>,
    today: LocalDate,
): RuleResult {
    val theirs = RecurringFormState.fromRule(current, accounts)
    val byId = accounts.associateBy { it.id }

    fun currency(id: AccountId?) = byId[id]?.currency

    fun value(state: RecurringFormState, account: AccountId?, amount: AmountExpression): Any =
        amount.evaluate(currency(account)?.let(CurrencyMinorUnits::of) ?: 2)

    fun from(state: RecurringFormState) = value(state, state.accountId, state.amount)
    fun to(state: RecurringFormState) = value(state, state.toAccountId, state.toAmount)

    fun conflict(): Nothing = throw DomainException.Conflict("The rule was changed")

    val kindChanged = mine.kind != opened.kind
    // Only a transfer has a second side; the form may still hold one it was offered on the way through another kind.
    val transfer = mine.kind == RuleKind.Transfer
    val accountChanged = kindChanged || mine.accountId != opened.accountId
    val toAccountChanged = kindChanged || transfer && mine.toAccountId != opened.toAccountId
    // The two sums of a transfer are one pair: a half from each side is a rate nobody typed.
    val amountsChanged = kindChanged || from(mine) != from(opened) || transfer && to(mine) != to(opened)
    val moneyChanged = accountChanged || toAccountChanged || amountsChanged
    val categoryChanged = kindChanged || mine.categoryId != opened.categoryId
    val payeeChanged = kindChanged || mine.payeeId != opened.payeeId
    val detailsChanged = moneyChanged || categoryChanged || payeeChanged
    if (detailsChanged && !kindChanged && theirs.kind != opened.kind) conflict()

    val moneyChangedThere = theirs.accountId != opened.accountId || theirs.toAccountId != opened.toAccountId ||
        from(theirs) != from(opened) || to(theirs) != to(opened)
    // An amount typed for one currency must not land on an account of another.
    if (!kindChanged && moneyChanged && moneyChangedThere &&
        (currency(mine.accountId) != currency(theirs.accountId) || transfer && currency(mine.toAccountId) != currency(theirs.toAccountId))
    ) {
        conflict()
    }

    fun <T> pick(changed: Boolean, field: RecurringFormState.() -> T): T = if (changed) mine.field() else theirs.field()
    fun <T> pick(field: RecurringFormState.() -> T): T = pick(mine.field() != opened.field(), field)

    val commentChanged = mine.comment != opened.comment
    val scheduleChanged = mine.rule() != opened.rule()
    if (scheduleChanged) {
        val otherUnit = theirs.interval != opened.interval && mine.interval == opened.interval
        val otherEnding = theirs.ending != opened.ending && mine.ending == opened.ending &&
            (mine.endDate != opened.endDate || mine.count != opened.count)
        if (otherUnit || otherEnding) conflict()
    }

    // Another unit or ending is shown with its own fields: those are written too, changed or not.
    val unitChanged = mine.interval != opened.interval
    val endingChanged = mine.ending != opened.ending
    fun <T> ofUnit(field: RecurringFormState.() -> T): T = pick(unitChanged || mine.field() != opened.field(), field)
    fun <T> ofEnding(field: RecurringFormState.() -> T): T = pick(endingChanged || mine.field() != opened.field(), field)

    val merged = theirs.copy(
        kind = if (kindChanged) mine.kind else theirs.kind,
        debt = if (kindChanged) mine.debt else theirs.debt,
        accountId = pick(accountChanged) { accountId },
        toAccountId = pick(toAccountChanged) { toAccountId },
        amount = pick(amountsChanged) { amount },
        toAmount = pick(amountsChanged) { toAmount },
        categoryId = pick(categoryChanged) { categoryId },
        payeeId = pick(payeeChanged) { payeeId },
        comment = pick(commentChanged) { comment },
        interval = pick { interval },
        step = ofUnit { step },
        calendarMonth = ofUnit { calendarMonth },
        dayStep = ofUnit { dayStep },
        weekdays = ofUnit { weekdays },
        monthDay = ofUnit { monthDay },
        startDate = pick { startDate },
        ending = pick { ending },
        endDate = ofEnding { endDate },
        count = ofEnding { count },
    )
    if (scheduleChanged && merged.rule() == null) conflict()
    val result = merged.toInput(accounts, current, handled, today)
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
