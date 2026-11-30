package app.moneytracker.core.rates

import app.moneytracker.core.model.money.CurrencyCode
import kotlinx.datetime.LocalDate

sealed interface RefreshResult {
    /** No account in a foreign currency and no foreign main currency. */
    data object NothingToTrack : RefreshResult

    /** Every tracked currency already has an official or manual rate for today. */
    data object UpToDate : RefreshResult

    /**
     * [official] got the bank's rate of [officialDate]; [market] fell back to the market rate
     * (bank unavailable or the currency is not quoted by it); [missing] got nothing.
     * [officialError] is why the bank was not used, if it failed.
     */
    data class Updated(
        val officialDate: LocalDate?,
        val official: Set<CurrencyCode>,
        val market: Set<CurrencyCode>,
        val missing: Set<CurrencyCode>,
        val officialError: Throwable?,
    ) : RefreshResult

    /** Neither source answered for any tracked currency. */
    data class Failed(val cause: Throwable) : RefreshResult
}

interface RatesRefresher {
    /** Downloads today's rates for [TrackedCurrencies] regardless of what is stored. */
    suspend fun refresh(): RefreshResult

    /** The once-a-day refresh on app start: does nothing when today's rates are stored already. */
    suspend fun refreshIfStale(): RefreshResult
}
