package app.moneta.core.rates.internal

import app.moneta.core.model.rate.BankRate
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.BankRateRepository
import app.moneta.core.rates.ServerOfficialRate
import app.moneta.core.rates.ServerRatesWriter

internal class DefaultServerRatesWriter(
    private val store: RateStore,
    private val bankRates: BankRateRepository,
) : ServerRatesWriter {

    override suspend fun writeOfficial(rates: List<ServerOfficialRate>) {
        for (rate in rates.sortedBy { it.market }) {
            store.writeServer(rate.date, rate.currency, rate.perUnit, if (rate.market) RateSource.MARKET else RateSource.CBA)
        }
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
