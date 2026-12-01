package app.moneytracker.core.rates.fake

import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import app.moneytracker.core.model.repository.BankRateRepository
import kotlinx.datetime.LocalDate

/** In-memory stand-in with the snapshot semantics of `SqlBankRateRepository`. */
class FakeBankRateRepository(initial: List<BankRate> = emptyList()) : BankRateRepository {
    var rates: List<BankRate> = initial
        private set

    override suspend fun saveSnapshot(date: LocalDate, rates: List<BankRate>) {
        val banks = rates.map { it.bank }.toSet()
        this.rates = this.rates.filterNot { it.date == date && it.bank in banks } + rates
    }

    override suspend fun snapshot(bank: Bank, date: LocalDate): List<BankRate> =
        rates.filter { it.bank == bank && it.date == date }

    override suspend fun latestSnapshotDate(bank: Bank, from: LocalDate, to: LocalDate): LocalDate? =
        rates.filter { it.bank == bank && it.date in from..to }.maxOfOrNull { it.date }
}
