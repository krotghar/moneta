package app.moneta.core.model.repository

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountBalance
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.PaymentSystem
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.rate.Bank
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

/**
 * A deleted account that a live operation or rule refers to is alive everywhere here, with its start balance: another
 * device may have deleted it without knowing of them. Once nothing refers to it, it is gone again if the start balance is
 * zero, or else live for good: money goes only with an account the user deletes.
 */
interface AccountRepository {
    /** Ordered by name (case-insensitive, Unicode-aware). */
    fun observeAccounts(includeArchived: Boolean = true): Flow<List<Account>>
    fun observeAccount(id: AccountId): Flow<Account?>

    /**
     * startBalance + sum(income) - sum(outcome) of the operations dated on or before [asOf]; `null` counts all of them,
     * including planned ones (the import check against Zenmoney balances).
     */
    fun observeBalances(asOf: LocalDate?): Flow<List<AccountBalance>>
    /** Sets [Account.countInSavings] by `AccountType.countsInSavingsByDefault()`. */
    suspend fun create(input: AccountInput, externalRef: ExternalRef? = null): AccountId
    /**
     * Leaves [Account.rateBank] and [Account.paymentSystem] as they are: they change only via [updateRateSettings].
     * Leaves [Account.countInSavings] as it is: it changes only via [updateCountInSavings].
     * Leaves [Account.goal] and [Account.loanPlan] as they are: they change only via [updatePlanning].
     */
    suspend fun update(id: AccountId, input: AccountInput)

    suspend fun updateRateSettings(id: AccountId, rateBank: Bank?, paymentSystem: PaymentSystem?)

    suspend fun updateCountInSavings(id: AccountId, countInSavings: Boolean)

    suspend fun updatePlanning(id: AccountId, goal: AccountGoal?, loanPlan: LoanPlan?)

    /** Throws Conflict if live operations or recurring operations reference the account. */
    suspend fun delete(id: AccountId)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Account?
}
