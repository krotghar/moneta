package app.moneta.core.rates.internal

import app.moneta.core.rates.BankRatesRefresher
import app.moneta.core.rates.RatesRefresher
import app.moneta.core.rates.RefreshResult
import app.moneta.core.rates.ServerRates
import kotlin.coroutines.cancellation.CancellationException

/**
 * The daily refresh: the official and market rates, then the bank snapshots. A failure of the banks does not change the result: the
 * official rates are what the budget needs, the bank rates only improve the prefill of foreign-currency amounts.
 * With a sync server the rates come from it first (S7); the own download then finds today fresh and does nothing,
 * or covers what the server did not have.
 */
internal class DailyRatesRefresher(
    private val rates: RatesRefresher,
    private val bankRates: BankRatesRefresher,
    private val server: ServerRates? = null,
) : RatesRefresher {

    /** The manual refresh of the rates screen: the bank rates are not shown there, so it does not wait for them. */
    override suspend fun refresh(): RefreshResult = rates.refresh()

    override suspend fun refreshIfStale(): RefreshResult {
        quietly { server?.pull() }
        return rates.refreshIfStale().also { quietly { bankRates.refreshIfStale() } }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next start tries again; the prefill falls back to the official rate meanwhile.
        }
    }
}
