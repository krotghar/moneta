package app.moneytracker.core.model.money

import com.ionspin.kotlin.bignum.integer.BigInteger

class CurrencyMismatchException(val expected: CurrencyCode, val actual: CurrencyCode) :
    IllegalArgumentException("Currency mismatch: expected $expected, got $actual")

data class Money(val amountMinor: Long, val currency: CurrencyCode) {

    val isZero: Boolean get() = amountMinor == 0L

    operator fun plus(other: Money): Money {
        requireSameCurrency(other)
        val sum = amountMinor + other.amountMinor
        if (((amountMinor xor sum) and (other.amountMinor xor sum)) < 0) {
            throw ArithmeticException("Money addition overflow")
        }
        return Money(sum, currency)
    }

    operator fun minus(other: Money): Money {
        requireSameCurrency(other)
        val diff = amountMinor - other.amountMinor
        if (((amountMinor xor other.amountMinor) and (amountMinor xor diff)) < 0) {
            throw ArithmeticException("Money subtraction overflow")
        }
        return Money(diff, currency)
    }

    operator fun unaryMinus(): Money {
        if (amountMinor == Long.MIN_VALUE) throw ArithmeticException("Money negation overflow")
        return Money(-amountMinor, currency)
    }

    fun toDecimalString(): String {
        val digits = CurrencyMinorUnits.of(currency)
        val negative = amountMinor < 0
        val magnitude = BigInteger.fromLong(amountMinor).abs().toString()
        val body = if (digits == 0) {
            magnitude
        } else {
            val padded = magnitude.padStart(digits + 1, '0')
            padded.dropLast(digits) + "." + padded.takeLast(digits)
        }
        return if (negative) "-$body" else body
    }

    private fun requireSameCurrency(other: Money) {
        if (other.currency != currency) throw CurrencyMismatchException(currency, other.currency)
    }

    companion object {
        fun zero(currency: CurrencyCode): Money = Money(0L, currency)

        fun ofDecimal(value: String, currency: CurrencyCode): Money {
            val scaled = parseScaledDecimal(value, CurrencyMinorUnits.of(currency))
            return Money(scaled.toLongExact(), currency)
        }
    }
}

fun Iterable<Money>.sum(currency: CurrencyCode): Money =
    fold(Money.zero(currency)) { acc, money -> acc + money }
