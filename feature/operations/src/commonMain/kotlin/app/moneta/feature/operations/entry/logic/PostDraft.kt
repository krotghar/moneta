package app.moneta.feature.operations.entry.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurringOperation
import kotlinx.datetime.LocalDate

/** Draft of «Провести»: what the rule says, dated [today]; `null` for a rule over a debt. */
internal fun postDraft(rule: RecurringOperation, today: LocalDate, accounts: List<Account>): EntryDraft? =
    EntryDraft.fromDetails(rule.details, today, rule.comment, emptySet(), accounts)?.copy(categoryTouched = true)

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
    else -> this
}

internal fun payingAccount(details: OperationDetails) = when (details) {
    is OperationDetails.Expense -> details.accountId
    is OperationDetails.Income -> details.accountId
    is OperationDetails.Transfer -> details.fromAccountId
    is OperationDetails.Debt -> null
}

internal fun fromMinor(details: OperationDetails): Long? = when (details) {
    is OperationDetails.Expense -> details.amountMinor
    is OperationDetails.Income -> details.amountMinor
    is OperationDetails.Transfer -> details.fromAmountMinor
    is OperationDetails.Debt -> null
}

internal fun categoryOf(details: OperationDetails): CategoryId? = when (details) {
    is OperationDetails.Expense -> details.categoryId
    is OperationDetails.Income -> details.categoryId
    is OperationDetails.Transfer -> details.categoryId
    is OperationDetails.Debt -> null
}
