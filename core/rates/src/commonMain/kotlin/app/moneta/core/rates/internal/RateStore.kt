package app.moneta.core.rates.internal

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.ExchangeRate
import app.moneta.core.model.rate.ExchangeRateId
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.rates.RatesCalendar.AMD
import app.moneta.core.rates.ServerOfficialRate
import app.moneta.core.rates.source.FetchedRate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate

/**
 * The only writer of rates. Every read-decide-write runs under one lock, so a manual edit cannot
 * slip between the merge check of a download and its write.
 */
internal class RateStore(private val repository: ExchangeRateRepository) {
    private val lock = Mutex()

    suspend fun stored(currency: CurrencyCode, from: LocalDate, to: LocalDate): List<ExchangeRate> =
        repository.observeRates(currency, AMD, from, to).first()

    suspend fun writeMarket(rate: FetchedRate): Unit = lock.withLock {
        val existing = stored(rate.currency, rate.date, rate.date).firstOrNull()
        if (RateMergePolicy.shouldWrite(existing, rate.perUnit, RateSource.MARKET)) {
            repository.upsert(rate.toInput(RateSource.MARKET))
        }
    }

    /** Rates published by the sync server, under the same merge rule as a download; one transaction for all of them. */
    suspend fun writeServer(rates: List<ServerOfficialRate>): Unit = lock.withLock {
        val toWrite = mutableListOf<ExchangeRateInput>()
        for ((currency, currencyRates) in rates.groupBy { it.currency }) {
            val existing = stored(currency, currencyRates.minOf { it.date }, currencyRates.maxOf { it.date }).associateBy { it.date }
            val accepted = mutableMapOf<LocalDate, ExchangeRateInput>()
            for (rate in currencyRates) {
                val source = if (rate.market) RateSource.MARKET else RateSource.CBA
                val pending = accepted[rate.date]
                val shouldWrite = if (pending != null) {
                    RateMergePolicy.shouldWrite(pending, rate.perUnit, source)
                } else {
                    RateMergePolicy.shouldWrite(existing[rate.date], rate.perUnit, source)
                }
                if (shouldWrite) accepted[rate.date] = ExchangeRateInput(rate.date, currency, AMD, rate.perUnit, source)
            }
            toWrite += accepted.values
        }
        repository.upsertAll(toWrite)
    }

    suspend fun writeManual(currency: CurrencyCode, date: LocalDate, perUnit: FixedDecimal): ExchangeRateId =
        lock.withLock { repository.upsert(ExchangeRateInput(date, currency, AMD, perUnit, RateSource.MANUAL)) }

    /** Returns `false` when the rate of that date is not manual and nothing was deleted. */
    suspend fun deleteManual(currency: CurrencyCode, date: LocalDate): Boolean = lock.withLock {
        val manual = stored(currency, date, date).firstOrNull { it.source == RateSource.MANUAL } ?: return false
        repository.delete(manual.id)
        true
    }

    /**
     * Writes official [rows] that the bank returned for [from]..[to] and returns how many rows were
     * written. For every currency in [rows] the bank has confirmed the whole range up to its last
     * published date, so market rows in that span are replaced by the official rate of the same
     * date or, on a non-working day, removed: the rate of the previous working day applies then.
     */
    suspend fun applyOfficial(rows: List<FetchedRate>, from: LocalDate, to: LocalDate): Int = lock.withLock {
        val toWrite = mutableListOf<ExchangeRateInput>()
        val toRemove = mutableListOf<ExchangeRate>()
        for ((currency, currencyRows) in rows.filter { it.date in from..to }.groupBy { it.currency }) {
            val existing = stored(currency, from, to).associateBy { it.date }
            val officialDates = currencyRows.map { it.date }.toSet()
            val lastOfficial = officialDates.max()
            currencyRows
                .filter { RateMergePolicy.shouldWrite(existing[it.date], it.perUnit, RateSource.CBA) }
                .mapTo(toWrite) { it.toInput(RateSource.CBA) }
            existing.values
                .filter { it.source == RateSource.MARKET && it.date <= lastOfficial && it.date !in officialDates }
                .let(toRemove::addAll)
        }
        repository.upsertAll(toWrite)
        toRemove.forEach { repository.delete(it.id) }
        toWrite.size
    }

    private fun FetchedRate.toInput(source: RateSource) = ExchangeRateInput(date, currency, AMD, perUnit, source)
}
