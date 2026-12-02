package app.moneytracker.core.analytics

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth

/** A reporting period: a month, a quarter, a year or a user range. Both ends are inclusive. */
sealed interface AnalyticsPeriod {
    val from: LocalDate
    val to: LocalDate

    /** The last calendar month of the period: quarters and years take their pace and trends from it. */
    val lastMonth: YearMonth

    /** The same kind of period [steps] periods away (negative — back); a custom range moves by its length in days. */
    fun shift(steps: Int): AnalyticsPeriod

    data class Month(val month: YearMonth) : AnalyticsPeriod {
        override val from: LocalDate get() = month.firstDay
        override val to: LocalDate get() = month.lastDay
        override val lastMonth: YearMonth get() = month
        override fun shift(steps: Int): AnalyticsPeriod = Month(month.plusMonths(steps))
    }

    data class Quarter(val year: Int, val quarter: Int) : AnalyticsPeriod {
        init {
            require(quarter in 1..4) { "Quarter must be 1..4: $quarter" }
        }

        override val from: LocalDate get() = YearMonth(year, quarter * 3 - 2).firstDay
        override val to: LocalDate get() = lastMonth.lastDay
        override val lastMonth: YearMonth get() = YearMonth(year, quarter * 3)
        override fun shift(steps: Int): AnalyticsPeriod {
            val index = year * 4 + (quarter - 1) + steps
            return Quarter(index.floorDiv(4), index.mod(4) + 1)
        }
    }

    data class Year(val year: Int) : AnalyticsPeriod {
        override val from: LocalDate get() = LocalDate(year, 1, 1)
        override val to: LocalDate get() = LocalDate(year, 12, 31)
        override val lastMonth: YearMonth get() = YearMonth(year, 12)
        override fun shift(steps: Int): AnalyticsPeriod = Year(year + steps)
    }

    data class Custom(override val from: LocalDate, override val to: LocalDate) : AnalyticsPeriod {
        init {
            require(from <= to) { "Period start $from is after its end $to" }
        }

        override val lastMonth: YearMonth get() = to.yearMonth
        override fun shift(steps: Int): AnalyticsPeriod {
            val length = from.daysUntil(to) + 1
            return Custom(from.plus(length * steps, DateTimeUnit.DAY), to.plus(length * steps, DateTimeUnit.DAY))
        }
    }
}

/** The same period one year earlier; 29 February becomes 28 February. */
fun AnalyticsPeriod.yearAgo(): AnalyticsPeriod = when (this) {
    is AnalyticsPeriod.Month -> AnalyticsPeriod.Month(month.plusMonths(-12))
    is AnalyticsPeriod.Quarter -> AnalyticsPeriod.Quarter(year - 1, quarter)
    is AnalyticsPeriod.Year -> AnalyticsPeriod.Year(year - 1)
    is AnalyticsPeriod.Custom -> AnalyticsPeriod.Custom(
        from.plus(-1, DateTimeUnit.YEAR), to.plus(-1, DateTimeUnit.YEAR),
    )
}

internal fun YearMonth.plusMonths(count: Int): YearMonth {
    val index = year * 12 + (month.ordinal) + count
    return YearMonth(index.floorDiv(12), index.mod(12) + 1)
}

/** Whole months from this month to [other] (negative when [other] is earlier). */
internal fun YearMonth.monthsUntil(other: YearMonth): Int =
    (other.year * 12 + other.month.ordinal) - (year * 12 + month.ordinal)
