package app.moneytracker.core.rates.source.bank

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType

/** AMD for one unit of [currency] as the bank publishes it now; a side the bank left empty or zero is `null`. */
data class FetchedBankRate(
    val bank: Bank,
    val type: BankRateType,
    val currency: CurrencyCode,
    val buy: FixedDecimal?,
    val sell: FixedDecimal?,
)

/**
 * Current rates of Armenian banks. None of the sources has history or a public contract, so a source throws
 * [app.moneytracker.core.rates.source.RatesSourceException] when the response no longer has the expected shape.
 */
interface BankRatesSource {
    val banks: Set<Bank>

    /** Rates of [banks] (a subset of [BankRatesSource.banks]); a bank missing from the response is absent. */
    suspend fun fetch(banks: Set<Bank>): List<FetchedBankRate>
}
