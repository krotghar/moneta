package app.moneytracker.feature.currency.calculator

import com.ionspin.kotlin.bignum.integer.BigInteger

/** Exact fraction: `100 ÷ 3` keeps its precision until the one final rounding. [den] is always positive, the fraction is reduced. */
internal class Rational private constructor(val num: BigInteger, val den: BigInteger) {

    operator fun plus(other: Rational) = of(num * other.den + other.num * den, den * other.den)
    operator fun minus(other: Rational) = of(num * other.den - other.num * den, den * other.den)
    operator fun times(other: Rational) = of(num * other.num, den * other.den)
    operator fun div(other: Rational) = of(num * other.den, den * other.num)

    val isZero: Boolean get() = num.isZero()

    /** Value scaled by `10^decimals` and rounded half away from zero. */
    fun roundTo(decimals: Int): BigInteger {
        val numerator = num * BigInteger.TEN.pow(decimals)
        val (quotient, remainder) = numerator.divrem(den)
        return when {
            remainder.abs() * BigInteger.TWO < den -> quotient
            numerator.isNegative -> quotient - BigInteger.ONE
            else -> quotient + BigInteger.ONE
        }
    }

    override fun equals(other: Any?): Boolean = other is Rational && num == other.num && den == other.den
    override fun hashCode(): Int = 31 * num.hashCode() + den.hashCode()
    override fun toString(): String = "$num/$den"

    companion object {
        fun of(num: BigInteger, den: BigInteger): Rational {
            require(!den.isZero()) { "Zero denominator" }
            val divisor = gcd(num.abs(), den.abs())
            val sign = if (den.isNegative) BigInteger.fromInt(-1) else BigInteger.ONE
            return Rational(sign * num / divisor, sign * den / divisor)
        }

        fun of(value: Long): Rational = of(BigInteger.fromLong(value), BigInteger.ONE)

        private fun gcd(a: BigInteger, b: BigInteger): BigInteger {
            var x = a
            var y = b
            while (!y.isZero()) {
                val rest = x % y
                x = y
                y = rest
            }
            return if (x.isZero()) BigInteger.ONE else x
        }
    }
}
