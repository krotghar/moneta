package app.moneta.core.model.account.plan

import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.common.PeriodUnit
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

internal fun PeriodUnit.toDateTimeUnit(): DateTimeUnit.DateBased = when (this) {
    PeriodUnit.DAY -> DateTimeUnit.DAY
    PeriodUnit.WEEK -> DateTimeUnit.WEEK
    PeriodUnit.MONTH -> DateTimeUnit.MONTH
    PeriodUnit.YEAR -> DateTimeUnit.YEAR
}

fun LoanTerms.endDate(): LocalDate? {
    val count = periodCount ?: return null
    val unit = periodUnit ?: return null
    return startDate.plus(count, unit.toDateTimeUnit())
}

fun LoanTerms.termMonths(): Int? {
    val count = periodCount ?: return null
    return when (periodUnit) {
        PeriodUnit.MONTH -> count
        PeriodUnit.YEAR -> count * 12
        else -> null
    }
}

fun LoanTerms.withEndDate(end: LocalDate): LoanTerms {
    val months = (end.year - startDate.year) * 12 + end.month.number - startDate.month.number
    return if (months >= 1 && startDate.plus(months, DateTimeUnit.MONTH) == end) {
        copy(periodCount = months, periodUnit = PeriodUnit.MONTH)
    } else {
        copy(periodCount = startDate.daysUntil(end), periodUnit = PeriodUnit.DAY)
    }
}
