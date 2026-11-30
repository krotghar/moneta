package app.moneytracker.core.model.money

import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlin.jvm.JvmInline

@JvmInline
value class FixedDecimal(val scaled: Long) : Comparable<FixedDecimal> {

    override fun compareTo(other: FixedDecimal): Int = scaled.compareTo(other.scaled)

    fun toPlainString(): String {
        val negative = scaled < 0
        val magnitude = BigInteger.fromLong(scaled).abs().toString().padStart(SCALE + 1, '0')
        val intPart = magnitude.dropLast(SCALE)
        val fracPart = magnitude.takeLast(SCALE).trimEnd('0')
        val body = if (fracPart.isEmpty()) intPart else "$intPart.$fracPart"
        return if (negative) "-$body" else body
    }

    override fun toString(): String = toPlainString()

    companion object {
        const val SCALE = 10

        fun parse(value: String): FixedDecimal =
            FixedDecimal(parseScaledDecimal(value, SCALE).toLongExact())

        fun ofRatio(numerator: Long, denominator: Long): FixedDecimal {
            if (denominator == 0L) throw ArithmeticException("Division by zero")
            val scaledNumerator = BigInteger.fromLong(numerator) * pow10(SCALE)
            val result = divideRoundHalfAwayFromZero(scaledNumerator, BigInteger.fromLong(denominator))
            return FixedDecimal(result.toLongExact())
        }
    }
}
