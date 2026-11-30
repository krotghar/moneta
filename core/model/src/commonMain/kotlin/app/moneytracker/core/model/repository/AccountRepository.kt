package app.moneytracker.core.model.repository

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountBalance
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.common.ExternalRef
import kotlinx.coroutines.flow.Flow

interface AccountRepository {
    /** Ordered by name (case-insensitive, Unicode-aware). */
    fun observeAccounts(includeArchived: Boolean = true): Flow<List<Account>>
    fun observeAccount(id: AccountId): Flow<Account?>

    /** startBalance + sum(income) - sum(outcome). */
    fun observeBalances(): Flow<List<AccountBalance>>
    suspend fun create(input: AccountInput, externalRef: ExternalRef? = null): AccountId
    suspend fun update(id: AccountId, input: AccountInput)

    /** Throws Conflict if live operations or recurring operations reference the account. */
    suspend fun delete(id: AccountId)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Account?
}
