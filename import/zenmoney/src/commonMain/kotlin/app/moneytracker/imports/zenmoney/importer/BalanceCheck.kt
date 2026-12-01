package app.moneytracker.imports.zenmoney.importer

import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.imports.zenmoney.model.BalanceMismatch
import app.moneytracker.imports.zenmoney.model.MappedAccount
import kotlinx.coroutines.flow.first

/** startBalance + sum of operations must equal the balance Zenmoney reports; differences go to the report. */
internal class BalanceCheck(
    private val accounts: AccountRepository,
    private val resolver: ReferenceResolver,
) {
    suspend fun check(mapped: List<MappedAccount>): List<BalanceMismatch> {
        val actualById = accounts.observeBalances(asOf = null).first().associate { it.accountId to it.balance }
        return mapped.mapNotNull { account ->
            val id = resolver.liveAccountId(account.zenId) ?: return@mapNotNull null
            val actual = actualById[id] ?: return@mapNotNull null
            if (actual == account.expectedBalance) null else BalanceMismatch(id, account.expectedBalance, actual)
        }
    }
}
