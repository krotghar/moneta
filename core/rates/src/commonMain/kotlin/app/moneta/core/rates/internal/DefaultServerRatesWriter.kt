package app.moneta.core.rates.internal

import app.moneta.core.model.rate.BankRate
import app.moneta.core.model.repository.BankRateRepository
import app.moneta.core.rates.ServerOfficialRate
import app.moneta.core.rates.ServerRatesWriter

private const val BATCH_SIZE = 500

internal class DefaultServerRatesWriter(
    private val store: RateStore,
    private val bankRates: BankRateRepository,
) : ServerRatesWriter {

    override suspend fun writeOfficial(rates: List<ServerOfficialRate>) {
        rates.sortedBy { it.market }.chunked(BATCH_SIZE).forEach { store.writeServer(it) }
    }

    /**
     * The server sends only the rows that changed, while a saved snapshot replaces the bank's whole day: the delivered
     * rows are laid over what is stored for that (date, bank).
     */
    override suspend fun writeBank(rates: List<BankRate>) {
        for ((date, rows) in rates.groupBy { it.date }) {
            val merged = rows.groupBy { it.bank }.flatMap { (bank, delivered) ->
                (bankRates.snapshot(bank, date) + delivered).associateBy { it.type to it.currency }.values
            }
            bankRates.saveSnapshot(date, merged)
        }
    }
}
