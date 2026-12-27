package app.moneta.feature.accounts.logic

import app.moneta.core.designsystem.undo.UndoRefused
import app.moneta.core.designsystem.undo.undoOnlyIf
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.rate.Bank
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

/**
 * Everything of an account a person can write. Undo works on it and not on [AccountForm]: the form loses the day 29–31
 * and unusual terms of an import.
 */
internal data class AccountState(
    val name: String,
    val type: AccountType,
    val currency: CurrencyCode,
    val inBudget: Boolean,
    val archived: Boolean,
    val startBalanceMinor: Long,
    val startDate: LocalDate,
    val loanTerms: LoanTerms?,
    val rateBank: Bank?,
    val paymentSystem: PaymentSystem?,
    val countInSavings: Boolean,
    val goal: AccountGoal?,
    val loanPlan: LoanPlan?,
)

internal fun Account.state(): AccountState = AccountState(
    name, type, currency, inBudget, archived, startBalance.amountMinor, startDate, loanTerms, rateBank, paymentSystem,
    countInSavings, goal, loanPlan,
)

/** The account as these writes leave it. */
internal fun accountState(
    input: AccountInput,
    rateSettings: Pair<Bank?, PaymentSystem?>,
    countInSavings: Boolean,
    goal: AccountGoal?,
    loanPlan: LoanPlan?,
): AccountState = AccountState(
    input.name, input.type, input.currency, input.inBudget, input.archived, input.startBalanceMinor, input.startDate,
    input.loanTerms, rateSettings.first, rateSettings.second, countInSavings, goal, loanPlan,
)

private const val CHANGED_SINCE = "Не вернуть: счёт с тех пор изменили"

/**
 * [current] with what the edit from [before] to [after] changed put back; the rest stays as the family has it now.
 * Fails when a field to put back no longer holds what the edit wrote.
 */
internal fun revert(current: AccountState, before: AccountState, after: AccountState): AccountState {
    var result = current
    fun <T> back(field: AccountState.() -> T, put: AccountState.() -> AccountState) {
        if (before.field() == after.field()) return
        undoOnlyIf(current.field() == after.field()) { CHANGED_SINCE }
        result = result.put()
    }
    back({ name }) { copy(name = before.name) }
    // Amounts are in the minor units of the currency.
    back({ currency to startBalanceMinor }) { copy(currency = before.currency, startBalanceMinor = before.startBalanceMinor) }
    back({ startDate }) { copy(startDate = before.startDate) }
    back({ inBudget }) { copy(inBudget = before.inBudget) }
    back({ archived }) { copy(archived = before.archived) }
    back({ rateBank }) { copy(rateBank = before.rateBank) }
    back({ paymentSystem }) { copy(paymentSystem = before.paymentSystem) }
    back({ countInSavings }) { copy(countInSavings = before.countInSavings) }
    back({ goal }) { copy(goal = before.goal) }
    // Half of one loan and half of another may be impossible.
    back({ Triple(type, loanTerms, loanPlan) }) { copy(type = before.type, loanTerms = before.loanTerms, loanPlan = before.loanPlan) }
    return result
}

private suspend fun AccountRepository.current(id: AccountId): AccountState =
    checkNotNull(observeAccount(id).first()) { "The account is gone" }.state()

internal suspend fun undoAccountEdit(accounts: AccountRepository, id: AccountId, before: AccountState, after: AccountState) {
    val current = accounts.current(id)
    val wanted = revert(current, before, after)
    val input = wanted.input()
    if (input != current.input()) accounts.update(id, input)
    if (wanted.rateBank != current.rateBank || wanted.paymentSystem != current.paymentSystem) {
        accounts.updateRateSettings(id, wanted.rateBank, wanted.paymentSystem)
    }
    if (wanted.countInSavings != current.countInSavings) accounts.updateCountInSavings(id, wanted.countInSavings)
    if (wanted.goal != current.goal || wanted.loanPlan != current.loanPlan) accounts.updatePlanning(id, wanted.goal, wanted.loanPlan)
}

/**
 * Deletes the new account if nobody has changed it and it has no goals, which would go with it; with operations on it
 * the repository refuses.
 */
internal suspend fun undoAccountCreate(accounts: AccountRepository, goals: SavingsGoalRepository, id: AccountId, written: AccountState) {
    undoOnlyIf(accounts.current(id) == written) { CHANGED_SINCE }
    undoOnlyIf(goals.observeGoals().first().none { it.accountId == id }) { "Не вернуть: у счёта есть цели" }
    try {
        accounts.delete(id)
    } catch (_: DomainException.Conflict) {
        throw UndoRefused("Не вернуть: у счёта есть операции")
    }
}

private fun AccountState.input() =
    AccountInput(name, type, currency, inBudget, archived, startBalanceMinor, startDate, loanTerms)
