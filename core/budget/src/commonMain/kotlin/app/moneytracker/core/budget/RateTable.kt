package app.moneytracker.core.budget

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRate
import kotlinx.datetime.LocalDate

/**
 * Rates to the main currency: the rate on the date or the latest one before it.
 * A stored main→X rate is used inverted when there is no X→main rate for that date.
 */
class RateTable(rates: List<ExchangeRate>, private val mainCurrency: CurrencyCode) {
    private val byCurrency: Map<CurrencyCode, List<Pair<LocalDate, FixedDecimal>>>

    init {
        val table = HashMap<CurrencyCode, HashMap<LocalDate, FixedDecimal>>()
        rates.filter { it.base == mainCurrency }.forEach { rate ->
            table.getOrPut(rate.quote) { HashMap() }[rate.date] = FixedDecimal.ofRatio(ONE_SCALED, rate.rate.scaled)
        }
        rates.filter { it.quote == mainCurrency }.forEach { rate ->
            table.getOrPut(rate.base) { HashMap() }[rate.date] = rate.rate
        }
        byCurrency = table.mapValues { (_, byDate) -> byDate.entries.map { it.key to it.value }.sortedBy { it.first } }
    }

    fun rateToMain(currency: CurrencyCode, date: LocalDate): FixedDecimal? {
        val entries = byCurrency[currency] ?: return null
        var low = 0
        var high = entries.size - 1
        var found: FixedDecimal? = null
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (entries[mid].first <= date) {
                found = entries[mid].second
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    private companion object {
        const val ONE_SCALED = 10_000_000_000L
    }
}
