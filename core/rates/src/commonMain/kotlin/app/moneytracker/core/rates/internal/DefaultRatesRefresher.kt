package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.core.rates.RatesRefresher
import app.moneytracker.core.rates.RefreshResult
import app.moneytracker.core.rates.TrackedCurrencies
import app.moneytracker.core.rates.source.MarketRatesSource
import app.moneytracker.core.rates.source.OfficialRatesSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

internal class DefaultRatesRefresher(
    private val official: OfficialRatesSource,
    private val market: MarketRatesSource,
    private val store: RateStore,
    private val tracked: TrackedCurrencies,
    private val clock: Clock,
) : RatesRefresher {
    private val mutex = Mutex()

    /**
     * Yerevan day and currencies of the last refresh where the bank answered and nothing was
     * missing. On weekends and before the bank publishes, no row is dated today, so the stored
     * rows alone would send every app start to the network.
     */
    private var completed: Pair<LocalDate, Set<CurrencyCode>>? = null

    override suspend fun refresh(): RefreshResult = mutex.withLock { download(tracked.observe().first()) }

    override suspend fun refreshIfStale(): RefreshResult = mutex.withLock {
        val currencies = tracked.observe().first()
        val today = RatesCalendar.today(clock)
        val doneToday = completed?.let { (day, done) -> day == today && done.containsAll(currencies) } == true
        val storedToday = currencies.all { currency ->
            store.stored(currency, today, today).any { it.source != RateSource.MARKET }
        }
        if (currencies.isNotEmpty() && (doneToday || storedToday)) RefreshResult.UpToDate else download(currencies)
    }

    private suspend fun download(currencies: Set<CurrencyCode>): RefreshResult {
        if (currencies.isEmpty()) return RefreshResult.NothingToTrack
        val today = RatesCalendar.today(clock)
        var officialError: Throwable? = null
        var officialDate: LocalDate? = null
        val officialDone = mutableSetOf<CurrencyCode>()
        try {
            val snapshot = official.latest()
            officialDate = snapshot.date
            val rows = snapshot.rates.filter { it.currency in currencies }
            store.applyOfficial(rows, snapshot.date, snapshot.date)
            officialDone += rows.map { it.currency }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            officialError = e
        }
        if (officialDone.isNotEmpty()) {
            try {
                replacePendingMarket(officialDone, today)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Pending market rows stay until the next refresh; today's official rates are saved.
            }
        }

        val marketDone = mutableSetOf<CurrencyCode>()
        var marketError: Throwable? = null
        for (currency in currencies - officialDone) {
            try {
                store.writeMarket(market.latest(currency))
                marketDone += currency
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                marketError = e
            }
        }
        if (officialError == null && officialDone.size + marketDone.size == currencies.size) {
            completed = today to currencies
        }
        if (officialDone.isEmpty() && marketDone.isEmpty()) {
            return RefreshResult.Failed(officialError ?: marketError ?: IllegalStateException("No rates"))
        }
        return RefreshResult.Updated(
            officialDate = officialDate,
            official = officialDone,
            market = marketDone,
            missing = currencies - officialDone - marketDone,
            officialError = officialError,
        )
    }

    /** Market rates saved while the bank was down get the official rate once it answers again. */
    private suspend fun replacePendingMarket(currencies: Set<CurrencyCode>, today: LocalDate) {
        val lookbackStart = today.minus(MARKET_LOOKBACK)
        val pending = currencies.mapNotNull { currency ->
            store.stored(currency, lookbackStart, today).firstOrNull { it.source == RateSource.MARKET }
        }
        if (pending.isEmpty()) return
        val from = pending.minOf { it.date }
        val rows = official.range(pending.map { it.base }.toSet(), from, today)
        store.applyOfficial(rows, from, today)
    }

    private companion object {
        val MARKET_LOOKBACK = DatePeriod(days = 92)
    }
}
