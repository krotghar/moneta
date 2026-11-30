package app.moneytracker.core.model.repository

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.rate.ExchangeRateId
import app.moneytracker.core.model.rate.ExchangeRateInput
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

interface ExchangeRateRepository {
    fun observeRates(base: CurrencyCode, quote: CurrencyCode, from: LocalDate, to: LocalDate): Flow<List<ExchangeRate>>
    fun observeRateOnOrBefore(base: CurrencyCode, quote: CurrencyCode, date: LocalDate): Flow<ExchangeRate?>

    /** By (date, base, quote). */
    suspend fun upsert(input: ExchangeRateInput): ExchangeRateId

    /** Same as [upsert] for each input, in one transaction; ids in input order. */
    suspend fun upsertAll(inputs: List<ExchangeRateInput>): List<ExchangeRateId>
    suspend fun delete(id: ExchangeRateId)
}
