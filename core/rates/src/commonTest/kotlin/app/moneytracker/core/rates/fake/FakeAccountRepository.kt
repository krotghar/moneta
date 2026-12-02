package app.moneytracker.core.rates.fake

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountBalance
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.PaymentSystem
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.repository.AccountRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.LocalDate

/** Reads only: the accounts are given up front. */
class FakeAccountRepository(private val accounts: List<Account>) : AccountRepository {
    override fun observeAccounts(includeArchived: Boolean): Flow<List<Account>> =
        flowOf(accounts.filter { includeArchived || !it.archived })

    override fun observeAccount(id: AccountId): Flow<Account?> = flowOf(accounts.firstOrNull { it.id == id })

    override fun observeBalances(asOf: LocalDate?): Flow<List<AccountBalance>> = error("not used")
    override suspend fun create(input: AccountInput, externalRef: ExternalRef?): AccountId = error("not used")
    override suspend fun update(id: AccountId, input: AccountInput): Unit = error("not used")
    override suspend fun updateRateSettings(id: AccountId, rateBank: Bank?, paymentSystem: PaymentSystem?): Unit =
        error("not used")
    override suspend fun updateCountInSavings(id: AccountId, countInSavings: Boolean): Unit = error("not used")
    override suspend fun delete(id: AccountId): Unit = error("not used")
    override suspend fun findByExternalRef(ref: ExternalRef): Account? = error("not used")
}
