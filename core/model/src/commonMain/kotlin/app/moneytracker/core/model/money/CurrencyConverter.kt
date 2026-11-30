package app.moneytracker.core.model.money

import com.ionspin.kotlin.bignum.integer.BigInteger

object CurrencyConverter {
    /** [rate] is the number of [target] units per one unit of the source currency. */
    fun convert(amount: Money, rate: FixedDecimal, target: CurrencyCode): Money {
        val sourceDigits = CurrencyMinorUnits.of(amount.currency)
        val targetDigits = CurrencyMinorUnits.of(target)
        val numerator = BigInteger.fromLong(amount.amountMinor) *
            BigInteger.fromLong(rate.scaled) *
            pow10(maxOf(0, targetDigits - sourceDigits))
        val denominator = pow10(FixedDecimal.SCALE) * pow10(maxOf(0, sourceDigits - targetDigits))
        val result = divideRoundHalfAwayFromZero(numerator, denominator)
        return Money(result.toLongExact(), target)
    }
}
