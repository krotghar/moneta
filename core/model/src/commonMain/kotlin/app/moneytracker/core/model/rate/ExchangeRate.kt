package app.moneytracker.core.model.rate

import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import kotlinx.datetime.LocalDate
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
value class ExchangeRateId(val value: Uuid)

enum class RateSource { CBA, MARKET, MANUAL }

data class ExchangeRateInput(
    val date: LocalDate,
    val base: CurrencyCode,
    val quote: CurrencyCode,
    val rate: FixedDecimal,
    val source: RateSource,
) {
    init {
        if (rate.scaled <= 0) throw DomainException.InvalidInput("Rate must be positive")
        if (base == quote) throw DomainException.InvalidInput("Rate base and quote must differ")
    }
}

data class ExchangeRate(
    val id: ExchangeRateId,
    val date: LocalDate,
    val base: CurrencyCode,
    val quote: CurrencyCode,
    val rate: FixedDecimal,
    val source: RateSource,
    val meta: RecordMeta,
)
