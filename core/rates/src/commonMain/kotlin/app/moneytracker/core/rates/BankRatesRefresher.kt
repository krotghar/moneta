package app.moneytracker.core.rates

import app.moneytracker.core.model.rate.Bank

sealed interface BankRefreshResult {
    /** No active account has a bank for its rate. */
    data object NothingToTrack : BankRefreshResult

    /** Every bank in use already has today's snapshot. */
    data object UpToDate : BankRefreshResult

    /**
     * [saved] got today's snapshot; [failed] got no usable rate from any source, with the last error.
     * [rejected] counts the rate values dropped by the sanity check against the official rate.
     */
    data class Updated(val saved: Set<Bank>, val failed: Map<Bank, Throwable>, val rejected: Int) : BankRefreshResult

    /** The official rates, needed to check the bank rates, are unavailable. */
    data class Failed(val cause: Throwable) : BankRefreshResult
}

/**
 * Daily snapshots of the rates of the banks set on accounts ([app.moneytracker.core.model.account.Account.rateBank]).
 * Runs together with [RatesRefresher]; the account form may call [refresh] after a bank is chosen.
 */
interface BankRatesRefresher {
    suspend fun refresh(): BankRefreshResult

    suspend fun refreshIfStale(): BankRefreshResult
}
