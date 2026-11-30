package app.moneytracker.core.rates.internal

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.rates.FailedRange
import app.moneytracker.core.rates.HistoryProgress
import app.moneytracker.core.rates.HistoryResult
import app.moneytracker.core.rates.RatesCalendar
import app.moneytracker.core.rates.RatesHistoryLoader
import app.moneytracker.core.rates.source.OfficialRatesSource
import kotlinx.datetime.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock

internal class DefaultRatesHistoryLoader(
    private val official: OfficialRatesSource,
    private val store: RateStore,
    private val clock: Clock,
) : RatesHistoryLoader {

    override suspend fun load(
        currencies: Set<CurrencyCode>,
        from: LocalDate,
        to: LocalDate,
        onProgress: (HistoryProgress) -> Unit,
    ): HistoryResult {
        val requested = currencies - RatesCalendar.AMD
        val start = maxOf(from, RatesCalendar.OFFICIAL_HISTORY_START)
        val end = minOf(to, RatesCalendar.today(clock))
        val notCoveredBefore = if (from < RatesCalendar.OFFICIAL_HISTORY_START) RatesCalendar.OFFICIAL_HISTORY_START else null
        if (requested.isEmpty() || start > end) return HistoryResult(0, emptySet(), emptyList(), notCoveredBefore)

        val chunks = (start.year..end.year).map { year ->
            maxOf(start, LocalDate(year, 1, 1)) to minOf(end, LocalDate(year, 12, 31))
        }
        var written = 0
        val returned = mutableSetOf<CurrencyCode>()
        val failed = mutableListOf<FailedRange>()
        chunks.forEachIndexed { index, (chunkFrom, chunkTo) ->
            try {
                val rows = official.range(requested, chunkFrom, chunkTo)
                returned += rows.map { it.currency }
                written += store.applyOfficial(rows.filter { it.currency in requested }, chunkFrom, chunkTo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += FailedRange(chunkFrom, chunkTo, e)
            }
            onProgress(HistoryProgress(index + 1, chunks.size))
        }
        val withoutRates = if (failed.size == chunks.size) emptySet() else requested - returned
        return HistoryResult(written, withoutRates, failed, notCoveredBefore)
    }
}
