package app.moneytracker.core.model.repository

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountBalance
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.PaymentSystem
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.rate.Bank
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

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
     */
    suspend fun update(id: AccountId, input: AccountInput)

    suspend fun updateRateSettings(id: AccountId, rateBank: Bank?, paymentSystem: PaymentSystem?)

    suspend fun updateCountInSavings(id: AccountId, countInSavings: Boolean)

    /** Throws Conflict if live operations or recurring operations reference the account. */
    suspend fun delete(id: AccountId)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Account?
}
