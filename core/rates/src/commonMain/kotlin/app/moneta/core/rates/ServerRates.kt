package app.moneta.core.rates

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.rate.BankRate
import kotlinx.datetime.LocalDate

/**
 * Rates from the sync server (S7). The daily refresh asks it first; the device's own download stays the fallback
 * and runs only for what is still stale afterwards. Bound by the sync client when the app has one.
 */
fun interface ServerRates {
    /** `false` when the device is not in a family or the server is unreachable. */
    suspend fun pull(): Boolean
}

/** An official (ЦБА) or market rate published by the server: AMD per one unit of [currency]. */
data class ServerOfficialRate(val date: LocalDate, val currency: CurrencyCode, val perUnit: FixedDecimal, val market: Boolean)

/** Writes server rates with the same rules as the device's own download (T8: manual is never overwritten). */
interface ServerRatesWriter {
    suspend fun writeOfficial(rates: List<ServerOfficialRate>)

    /** Changed rows of bank snapshots: laid over the stored (date, bank) snapshot. */
    suspend fun writeBank(rates: List<BankRate>)
}
