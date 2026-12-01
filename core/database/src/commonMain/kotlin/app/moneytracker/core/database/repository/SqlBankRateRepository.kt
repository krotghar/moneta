package app.moneytracker.core.database.repository

import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.internal.toDbDate
import app.moneytracker.core.database.internal.toInstant
import app.moneytracker.core.database.internal.toLocalDate
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.model.repository.BankRateRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import app.moneytracker.core.database.Bank_rate as BankRateRow

/** A cache of what the banks published: no record meta and no change log, unlike the user's records. */
internal class SqlBankRateRepository(
    private val database: MoneyTrackerDatabase,
    private val dispatcher: CoroutineDispatcher,
) : BankRateRepository {
    private val queries get() = database.bankRateQueries

    override suspend fun saveSnapshot(date: LocalDate, rates: List<BankRate>) {
        rates.forEach { rate ->
            if (rate.date != date) throw DomainException.InvalidInput("Snapshot of $date has a rate of ${rate.date}")
            if (rate.buy == null && rate.sell == null) throw DomainException.InvalidInput("Bank rate without buy and sell")
            if ((rate.buy?.scaled ?: 1) <= 0 || (rate.sell?.scaled ?: 1) <= 0) {
                throw DomainException.InvalidInput("Bank rate must be positive")
            }
        }
        withContext(dispatcher) {
            database.transaction {
                rates.map { it.bank }.distinct().forEach { queries.deleteSnapshot(date.toDbDate(), it.name) }
                rates.forEach { rate ->
                    queries.insert(
                        BankRateRow(
                            date = date.toDbDate(),
                            bank = rate.bank.name,
                            type = rate.type.name,
                            currency = rate.currency.value,
                            buy = rate.buy?.scaled,
                            sell = rate.sell?.scaled,
                            fetched_at = rate.fetchedAt.toEpochMilliseconds(),
                        ),
                    )
                }
            }
        }
    }

    override suspend fun snapshot(bank: Bank, date: LocalDate): List<BankRate> = withContext(dispatcher) {
        queries.selectSnapshot(date.toDbDate(), bank.name).executeAsList().map { it.toDomain() }
    }

    override suspend fun latestSnapshotDate(bank: Bank, from: LocalDate, to: LocalDate): LocalDate? =
        withContext(dispatcher) {
            queries.latestDate(bank.name, from.toDbDate(), to.toDbDate()).executeAsOne().MAX?.toLocalDate()
        }
}

private fun BankRateRow.toDomain() = BankRate(
    date = date.toLocalDate(),
    bank = Bank.valueOf(bank),
    type = BankRateType.valueOf(type),
    currency = CurrencyCode(currency),
    buy = buy?.let(::FixedDecimal),
    sell = sell?.let(::FixedDecimal),
    fetchedAt = fetched_at.toInstant(),
)
