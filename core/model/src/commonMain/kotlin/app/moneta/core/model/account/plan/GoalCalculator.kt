package app.moneta.core.model.account.plan

import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.money.toLongExact
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

data class GoalProgress(val percent: Int, val remainingMinor: Long, val reached: Boolean)

fun progress(balanceMinor: Long, goal: AccountGoal): GoalProgress {
    val reached = balanceMinor >= goal.amountMinor
    val rounded = (BigInteger.fromLong(balanceMinor.coerceIn(0L, goal.amountMinor)) * BigInteger.fromInt(100))
        .divRound(BigInteger.fromLong(goal.amountMinor)).intValue()
    val percent = rounded.coerceIn(0, 100).let { if (!reached && it == 100) 99 else it }
    return GoalProgress(percent, maxOf(goal.amountMinor - balanceMinor, 0L), reached)
}

fun monthsUntil(today: LocalDate, date: LocalDate): Int {
    val whole = (date.year * 12 + date.month.number) - (today.year * 12 + today.month.number)
    return whole - if (date.day < today.day) 1 else 0
}

/**
 * Monthly contribution that brings [balanceMinor] to the goal by its date; deposit at the end of each month.
 * With capitalization and a positive rate, r = rate / 1200, q = (1 + r)^m, C = (G - B * q) * r / (q - 1);
 * otherwise C = (G - B) / m. Rounded up to a multiple of [roundUpStepMinor]; `0` when interest alone suffices.
 */
fun monthlyContributionMinor(
    balanceMinor: Long,
    goal: AccountGoal,
    today: LocalDate,
    terms: LoanTerms?,
    roundUpStepMinor: Long,
): Long? {
    val date = goal.date ?: return null
    if (balanceMinor >= goal.amountMinor) return null
    val months = monthsUntil(today, date)
    if (months < 1) return null
    val g = BigInteger.fromLong(goal.amountMinor)
    val b = BigInteger.fromLong(balanceMinor)
    val numerator: BigInteger
    val denominator: BigInteger
    if (terms != null && terms.capitalization && terms.interestRatePercent.scaled > 0) {
        val n = monthlyRateNumerator(terms.interestRatePercent)
        val d = monthlyRateDenominator()
        val grown = (d + n).pow(months)
        val base = d.pow(months)
        numerator = (g * base - b * grown) * n
        denominator = d * (grown - base)
    } else {
        numerator = g - b
        denominator = BigInteger.fromInt(months)
    }
    if (numerator.signum() <= 0) return 0L
    val step = BigInteger.fromLong(roundUpStepMinor)
    val units = (numerator + denominator * step - BigInteger.ONE) / (denominator * step)
    return (units * step).toLongExact()
}
