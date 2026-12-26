package app.moneta.feature.operations.table.logic

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.accountIds
import app.moneta.core.model.recurring.PlannedOccurrence
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.feature.operations.entry.logic.EntryResult
import app.moneta.feature.operations.entry.logic.debtPostDraft
import app.moneta.feature.operations.entry.logic.postDraft
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth

/** What «Провести» of the table does with an occurrence. */
internal sealed interface PostWay {
    /** At once, dated by `postDate`. */
    data object Now : PostWay

    /** An occurrence of a past month: the date decides which month pays, so the user picks one of the two. */
    data class AskDate(val today: LocalDate, val planned: LocalDate) : PostWay

    /** Something is left to enter or to choose: the entry form. */
    data object Form : PostWay

    companion object {
        /** [goalAccounts] — accounts with open goals: the form asks which goal the money goes to or comes from. */
        fun of(occurrence: PlannedOccurrence, accounts: List<Account>, today: LocalDate, goalAccounts: Set<AccountId>): PostWay = when {
            needsForm(occurrence.rule, accounts, today, goalAccounts) -> Form
            occurrence.date.yearMonth > today.yearMonth -> Form
            occurrence.date.yearMonth < today.yearMonth -> AskDate(today, occurrence.date)
            else -> Now
        }

        private fun needsForm(rule: RecurringOperation, accounts: List<Account>, today: LocalDate, goalAccounts: Set<AccountId>): Boolean {
            val details = rule.details
            if (postInput(rule, today, accounts) == null) return true
            if (details !is OperationDetails.Debt && details.accountIds().any { it in goalAccounts }) return true
            return when (details) {
                is OperationDetails.Expense -> details.original != null
                is OperationDetails.Income -> details.original != null
                is OperationDetails.Transfer -> details.accountIds().map { id -> accounts.first { it.id == id }.currency }.distinct().size > 1
                is OperationDetails.Debt -> false
            }
        }
    }
}

/** What «Провести» of the entry form writes when nothing is changed in it; `null` when the form would refuse. */
internal fun postInput(rule: RecurringOperation, date: LocalDate, accounts: List<Account>): OperationInput? {
    val details = rule.details
    if (details is OperationDetails.Debt) {
        val draft = debtPostDraft(rule, date, accounts)?.takeIf { it.validate(accounts) == null } ?: return null
        return draft.toInput(accounts, details.counterpartyId, iOwe = false)
    }
    return (postDraft(rule, date, accounts)?.toInput(accounts) as? EntryResult.Valid)?.input
}
