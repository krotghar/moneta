package app.moneytracker.core.rates

import app.moneytracker.core.model.money.CurrencyCode
import kotlinx.datetime.LocalDate

data class HistoryProgress(val doneChunks: Int, val totalChunks: Int)

data class FailedRange(val from: LocalDate, val to: LocalDate, val cause: Throwable)

/**
 * [written] — rows inserted or changed; [withoutRates] — requested currencies the bank returned
 * nothing for in the loaded ranges (not quoted, or not yet quoted then); [failed] — ranges to
 * retry; [notCoveredBefore] — set when the request started before the bank's archive does.
 */
data class HistoryResult(
    val written: Int,
    val withoutRates: Set<CurrencyCode>,
    val failed: List<FailedRange>,
    val notCoveredBefore: LocalDate?,
)

/** Official rate history for import (2.4): loaded by calendar years, one request per year. */
interface RatesHistoryLoader {
    suspend fun load(
        currencies: Set<CurrencyCode>,
        from: LocalDate,
        to: LocalDate,
        onProgress: (HistoryProgress) -> Unit = {},
    ): HistoryResult
}
