package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.feature.operations.entry.debt.DebtDraft
import app.moneta.feature.operations.entry.debt.DebtEntryKind
import kotlinx.datetime.LocalDate

/** Draft of «Провести»: what the rule says, dated [today]; `null` for a rule over a debt. */
internal fun postDraft(rule: RecurringOperation, today: LocalDate, accounts: List<Account>): EntryDraft? =
    EntryDraft.fromDetails(rule.details, today, rule.comment, emptySet(), accounts)

/** Draft of «Провести» of a debt rule, dated [today]; `null` for a rule over anything but a debt. */
internal fun debtPostDraft(rule: RecurringOperation, today: LocalDate, accounts: List<Account>): DebtDraft? {
    val debt = rule.details as? OperationDetails.Debt ?: return null
    val digits = accounts.firstOrNull { it.id == debt.accountId }?.let { CurrencyMinorUnits.of(it.currency) } ?: 2
    return DebtDraft(
        kind = if (debt.direction == DebtDirection.GIVEN) DebtEntryKind.GIVE else DebtEntryKind.TAKE,
        personId = debt.counterpartyId,
        newPersonName = null,
        accountId = debt.accountId,
        amount = AmountExpression.ofMinor(debt.amountMinor, digits),
        date = today,
        categoryId = debt.categoryId,
        comment = rule.comment,
    )
}

/** The typed amount of «Провести» of a debt differs from the rule's: the switch «Новая сумма для следующих» appears. */
internal fun debtAmountDiffers(rule: RecurringOperation, typedMinor: Long): Boolean =
    typedMinor > 0 && typedMinor != (rule.details as OperationDetails.Debt).amountMinor

/** How the amount typed on «Провести» stands against the rule. */
internal sealed interface PostChange {
    /** The same amounts as in the rule. */
    data object Same : PostChange

    /**
     * Other amounts. [delta] is the typed amount minus the rule's, in the currency of the paying account; zero when
     * only the credited amount of a transfer between currencies differs.
     */
    data class Differs(val delta: Money) : PostChange
}

/**
 * Compares the amounts of [draft] with [rule]. `null` when there is nothing to compare: the draft is not valid yet,
 * or it pays from an account of another currency than the rule (the amounts are not comparable, nor can they
 * become the rule's).
 */
internal fun postChange(draft: EntryDraft, accounts: List<Account>, rule: RecurringOperation): PostChange? {
    val typed = (draft.toInput(accounts) as? EntryResult.Valid)?.input?.details ?: return null
    fun currencyOf(id: app.moneta.core.model.account.AccountId?) = id?.let { found -> accounts.firstOrNull { it.id == found }?.currency }
    val ruleDetails = rule.details
    if (currencyOf(payingAccount(typed)) != currencyOf(payingAccount(ruleDetails))) return null
    if (typed is OperationDetails.Transfer && ruleDetails is OperationDetails.Transfer &&
        currencyOf(typed.toAccountId) != currencyOf(ruleDetails.toAccountId)
    ) {
        return null
    }
    val ruleCurrency = currencyOf(payingAccount(ruleDetails)) ?: return null
    val typedFrom = fromMinor(typed) ?: return null
    val ruleFrom = fromMinor(ruleDetails) ?: return null
    val same = typedFrom == ruleFrom &&
        (typed as? OperationDetails.Transfer)?.toAmountMinor == (ruleDetails as? OperationDetails.Transfer)?.toAmountMinor
    return if (same) PostChange.Same else PostChange.Differs(Money(typedFrom - ruleFrom, ruleCurrency))
}

/** The rule's details with the amounts of [typed]; account, category and payee stay the rule's own. */
internal fun OperationDetails.withAmountsOf(typed: OperationDetails): OperationDetails = when {
    this is OperationDetails.Expense && typed is OperationDetails.Expense -> copy(amountMinor = typed.amountMinor)
    this is OperationDetails.Income && typed is OperationDetails.Income -> copy(amountMinor = typed.amountMinor)
    this is OperationDetails.Transfer && typed is OperationDetails.Transfer ->
        copy(fromAmountMinor = typed.fromAmountMinor, toAmountMinor = typed.toAmountMinor)
    this is OperationDetails.Debt && typed is OperationDetails.Debt -> copy(amountMinor = typed.amountMinor)
    else -> this
}

/**
 * With the payee of the stored record [now] where the form has no field for it: it may have been merged meanwhile, and
 * there would be nowhere to choose another one.
 */
internal fun OperationDetails.withHiddenPayeeOf(now: OperationDetails?): OperationDetails = when {
    this is OperationDetails.Income && payeeId != null && now is OperationDetails.Income -> copy(payeeId = now.payeeId)
    this is OperationDetails.Debt && now is OperationDetails.Debt -> copy(counterpartyId = now.counterpartyId)
    else -> this
}

internal fun payingAccount(details: OperationDetails) =
    if (details is OperationDetails.Debt) null else details.primaryAccountId()

internal fun fromMinor(details: OperationDetails): Long? = when (details) {
    is OperationDetails.Expense -> details.amountMinor
    is OperationDetails.Income -> details.amountMinor
    is OperationDetails.Transfer -> details.fromAmountMinor
    is OperationDetails.Debt -> null
}
