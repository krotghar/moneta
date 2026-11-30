package app.moneytracker.core.rates

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.CurrencyMinorUnits
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.rate.ExchangeRate
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.rates.RatesCalendar.AMD
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

sealed interface Conversion {
    /** [rates] are the stored rates used (none for AMD and same-currency), for the breakdown. */
    data class Converted(val result: Money, val rates: List<ExchangeRate>) : Conversion

    /** No rate on or before the date for [currency]. */
    data class MissingRate(val currency: CurrencyCode, val date: LocalDate) : Conversion
}

/**
 * Converts by the rate on or before the date (a weekend uses the last working day). Non-AMD
 * pairs go through AMD in one exact step: `amount * rate(src) / rate(target)`, rounded once,
 * half away from zero (T3).
 */
interface RateConverter {
    suspend fun convert(amount: Money, target: CurrencyCode, date: LocalDate): Conversion

    /** Preloads every stored rate of [currencies] up to [until] for many synchronous conversions. */
    suspend fun table(currencies: Set<CurrencyCode>, until: LocalDate): RateTable
}

class RateTable internal constructor(private val rates: Map<CurrencyCode, List<ExchangeRate>>) {

    fun rateOn(currency: CurrencyCode, date: LocalDate): ExchangeRate? {
        val list = rates[currency] ?: return null
        var low = 0
        var high = list.size - 1
        var found: ExchangeRate? = null
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (list[mid].date <= date) {
                found = list[mid]
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    fun convert(amount: Money, target: CurrencyCode, date: LocalDate): Conversion =
        convertWith(amount, target, date) { rateOn(it, date) }
}

internal class RepositoryRateConverter(private val repository: ExchangeRateRepository) : RateConverter {

    override suspend fun convert(amount: Money, target: CurrencyCode, date: LocalDate): Conversion {
        val found = (setOf(amount.currency, target) - AMD)
            .associateWith { repository.observeRateOnOrBefore(it, AMD, date).first() }
        return convertWith(amount, target, date) { found[it] }
    }

    override suspend fun table(currencies: Set<CurrencyCode>, until: LocalDate): RateTable =
        RateTable((currencies - AMD).associateWith { repository.observeRates(it, AMD, EARLIEST, until).first() })

    private companion object {
        val EARLIEST = LocalDate(1900, 1, 1)
    }
}

private fun convertWith(
    amount: Money,
    target: CurrencyCode,
    date: LocalDate,
    rateOf: (CurrencyCode) -> ExchangeRate?,
): Conversion {
    if (amount.currency == target) return Conversion.Converted(amount, emptyList())
    val sourceStored = if (amount.currency == AMD) null else rateOf(amount.currency) ?: return Conversion.MissingRate(amount.currency, date)
    val targetStored = if (target == AMD) null else rateOf(target) ?: return Conversion.MissingRate(target, date)
    val sourceRate = sourceStored?.rate ?: ONE
    val targetRate = targetStored?.rate ?: ONE
    val used = listOfNotNull(sourceStored, targetStored)
    val numerator = BigInteger.fromLong(amount.amountMinor) * BigInteger.fromLong(sourceRate.scaled) *
        BigInteger.TEN.pow(CurrencyMinorUnits.of(target))
    val denominator = BigInteger.fromLong(targetRate.scaled) * BigInteger.TEN.pow(CurrencyMinorUnits.of(amount.currency))
    return Conversion.Converted(Money(roundHalfAwayFromZero(numerator, denominator), target), used)
}

private val ONE = FixedDecimal.parse("1")

private fun roundHalfAwayFromZero(numerator: BigInteger, denominator: BigInteger): Long {
    val (quotient, remainder) = numerator.divrem(denominator)
    val rounded = when {
        remainder.abs() * BigInteger.TWO < denominator -> quotient
        numerator.isNegative -> quotient - BigInteger.ONE
        else -> quotient + BigInteger.ONE
    }
    return try {
        rounded.longValue(exactRequired = true)
    } catch (e: ArithmeticException) {
        throw ArithmeticException("Converted amount does not fit into Long")
    }
}
