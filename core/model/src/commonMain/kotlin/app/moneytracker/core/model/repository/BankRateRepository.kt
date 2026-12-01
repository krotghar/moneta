package app.moneytracker.core.model.repository

import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRate
import kotlinx.datetime.LocalDate

/** Daily snapshots of bank rates: a local cache of what the banks published, outside the change log. */
interface BankRateRepository {
    /** Replaces the snapshot of [date] for every bank present in [rates], in one transaction. */
    suspend fun saveSnapshot(date: LocalDate, rates: List<BankRate>)

    suspend fun snapshot(bank: Bank, date: LocalDate): List<BankRate>

    /** The latest date in [from]..[to] that has a snapshot of [bank]. */
    suspend fun latestSnapshotDate(bank: Bank, from: LocalDate, to: LocalDate): LocalDate?
}
