package app.moneta.core.model.account.plan

import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.toLongExact
import com.ionspin.kotlin.bignum.integer.BigInteger
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

data class DepositAccrual(val date: LocalDate, val interestMinor: Long, val balanceAfterMinor: Long)

private const val OPEN_ENDED_ROWS = 120
private const val MAX_STEPS = 100_000

fun accrualDates(terms: LoanTerms, after: LocalDate, limit: Int?): List<LocalDate> {
    val end = terms.endDate()
    val unit = terms.payoffUnit
    if (unit == null) {
        return if (end != null && end > after && (limit == null || limit > 0)) listOf(end) else emptyList()
    }
    val step = terms.payoffStep ?: 1
    if (step < 1) return emptyList()
    val cap = limit ?: if (end == null) OPEN_ENDED_ROWS else Int.MAX_VALUE
    val result = ArrayList<LocalDate>()
    var k = 1
    while (result.size < cap && k <= MAX_STEPS) {
        val date = terms.startDate.plus(k * step, unit.toDateTimeUnit())
        if (end != null && date > end) break
        if (date > after) result += date
        k++
    }
    return result
}

fun accruals(balanceMinor: Long, terms: LoanTerms, today: LocalDate, limit: Int?): List<DepositAccrual> {
    val dates = accrualDates(terms, today, limit)
    val unit = terms.payoffUnit
    if (unit == null) {
        val date = dates.firstOrNull() ?: return emptyList()
        val days = terms.startDate.daysUntil(date)
        val interest = BigInteger.fromLong(balanceMinor) *
            BigInteger.fromLong(terms.interestRatePercent.scaled) * BigInteger.fromInt(days)
        val interestMinor = interest.divRound(BigInteger.fromInt(36500) * BigInteger.TEN.pow(10)).toLongExact()
        return listOf(DepositAccrual(date, interestMinor, balanceMinor + interestMinor))
    }
    val step = terms.payoffStep ?: 1
    var base = balanceMinor
    return dates.map { date ->
        val interest = periodInterestMinor(base, terms.interestRatePercent, unit, step)
        if (terms.capitalization) base += interest
        DepositAccrual(date, interest, base)
    }
}
