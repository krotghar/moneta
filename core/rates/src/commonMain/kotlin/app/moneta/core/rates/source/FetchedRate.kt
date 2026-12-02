package app.moneta.core.rates.source

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import kotlinx.datetime.LocalDate

/** [perUnit] is AMD for one unit of [currency], already divided by the source's nominal. */
data class FetchedRate(
    val currency: CurrencyCode,
    val date: LocalDate,
    val perUnit: FixedDecimal,
)

/** The latest published official rates; [date] comes from the response, not from the request. */
data class OfficialSnapshot(
    val date: LocalDate,
    val rates: List<FetchedRate>,
)

class RatesSourceException(message: String, cause: Throwable? = null) : Exception(message, cause)
