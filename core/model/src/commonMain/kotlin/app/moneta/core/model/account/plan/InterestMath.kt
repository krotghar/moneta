package app.moneta.core.model.account.plan

import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.divideRoundHalfAwayFromZero
import app.moneta.core.model.money.toLongExact
import com.ionspin.kotlin.bignum.integer.BigInteger

private val RATE_SCALE: BigInteger = BigInteger.TEN.pow(FixedDecimal.SCALE)

internal fun BigInteger.divRound(denominator: BigInteger): BigInteger =
    divideRoundHalfAwayFromZero(this, denominator)

internal fun monthlyRateNumerator(ratePercent: FixedDecimal): BigInteger = BigInteger.fromLong(ratePercent.scaled)

internal fun monthlyRateDenominator(): BigInteger = BigInteger.fromInt(1200) * RATE_SCALE

fun periodInterestMinor(balanceMinor: Long, ratePercent: FixedDecimal, unit: PeriodUnit, step: Int): Long {
    val (factor, divisor) = when (unit) {
        PeriodUnit.MONTH -> step to 1200
        PeriodUnit.YEAR -> step to 100
        PeriodUnit.DAY -> step to 36500
        PeriodUnit.WEEK -> 7 * step to 36500
    }
    val numerator = BigInteger.fromLong(balanceMinor) * BigInteger.fromLong(ratePercent.scaled) * BigInteger.fromInt(factor)
    return numerator.divRound(BigInteger.fromInt(divisor) * RATE_SCALE).toLongExact()
}
