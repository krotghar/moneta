package app.moneta.core.analytics.report

import app.moneta.core.analytics.AnalyticsBook
import app.moneta.core.analytics.AnalyticsWarning
import app.moneta.core.analytics.FlowType
import app.moneta.core.analytics.plusMonths
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.minus
import kotlinx.datetime.yearMonth
import kotlin.math.roundToInt

/** [days] is `null` while fewer than [AGE_OF_MONEY_SPENDS] spends happened by [date]. */
data class AgeOfMoneyPoint(val month: YearMonth, val date: LocalDate, val days: Int?)

/**
 * "Age of money", as in YNAB: every budget inflow joins a queue with its date, every spend takes the oldest money
 * first (FIFO); the age on a date is the plain average age of the last [AGE_OF_MONEY_SPENDS] spends by then.
 * Transfers between budget accounts are not in it; amounts are in the main currency at the rate of the operation day.
 */
data class AgeOfMoneyReport(
    /** Today. */
    val current: AgeOfMoneyPoint,
    /** Days now minus days on the same day a month ago; `null` when either is unknown. */
    val changeMonth: Int?,
    /** The end of each month, the current month — today. */
    val points: List<AgeOfMoneyPoint>,
    /** Spends by today. */
    val spends: Int,
    /** Start balances of budget accounts left out: no rate on their start date. */
    val warnings: List<AnalyticsWarning>,
)

const val AGE_OF_MONEY_SPENDS = 10

private class Piece(val day: Long, var left: Long)

/** Ages of the spends in date order: [days] of a spend is its money-weighted age. */
private class SpendAges(val dates: List<LocalDate>, val days: List<Double>, val warnings: List<AnalyticsWarning>) {
    fun at(date: LocalDate): Int? {
        val end = dates.indexOfLast { it <= date } + 1
        if (end < AGE_OF_MONEY_SPENDS) return null
        var sum = 0.0
        for (i in end - AGE_OF_MONEY_SPENDS until end) sum += days[i]
        return (sum / AGE_OF_MONEY_SPENDS).roundToInt()
    }
}

private fun AnalyticsBook.spendAges(): SpendAges {
    val warnings = ArrayList<AnalyticsWarning>()
    val starts = input.accounts.filter { it.inBudget && it.startBalance.amountMinor != 0L }
        .mapNotNull { account ->
            val main = converter.convert(account.startBalance, account.startDate)
            if (main == null) warnings += AnalyticsWarning.MissingBalanceRate(account.id, account.startDate, account.currency)
            main?.let { account.startDate to it.amountMinor }
        }
        .sortedBy { it.first }
    val queue = ArrayDeque<Piece>()
    // Money spent before it came in: the next inflows pay it off first, so the queue never holds more than the balance.
    var deficit = 0L

    fun inflow(date: LocalDate, amount: Long) {
        val paid = minOf(deficit, amount)
        deficit -= paid
        if (amount > paid) queue.addLast(Piece(date.toEpochDays(), amount - paid))
    }

    /** Takes [amount] from the oldest money; returns Σ(part × days), the part not covered counts 0 days. */
    fun take(date: LocalDate, amount: Long): Double {
        val day = date.toEpochDays()
        var rest = amount
        var weighted = 0.0
        while (rest > 0 && queue.isNotEmpty()) {
            val piece = queue.first()
            val part = minOf(rest, piece.left)
            weighted += part.toDouble() * (day - piece.day)
            piece.left -= part
            rest -= part
            if (piece.left == 0L) queue.removeFirst()
        }
        deficit += rest
        return weighted
    }

    val dates = ArrayList<LocalDate>()
    val days = ArrayList<Double>()
    var next = 0
    fun startsThrough(date: LocalDate) {
        while (next < starts.size && starts[next].first <= date) {
            val (day, amount) = starts[next++]
            if (amount > 0) inflow(day, amount) else take(day, -amount)
        }
    }
    for (flow in flows) {
        startsThrough(flow.date)
        val amount = flow.amount.amountMinor
        if (amount == 0L) continue
        when (flow.type) {
            FlowType.INCOME, FlowType.REFUND -> inflow(flow.date, amount)
            FlowType.EXPENSE, FlowType.SET_ASIDE -> {
                dates += flow.date
                days += take(flow.date, amount) / amount
            }
        }
    }
    return SpendAges(dates, days, warnings)
}

fun AnalyticsBook.ageOfMoney(months: Int = 12): AgeOfMoneyReport {
    require(months > 0) { "months must be positive: $months" }
    val ages = spendAges()
    val lastMonth = today.yearMonth
    val points = monthRange(lastMonth.plusMonths(-(months - 1)), lastMonth).map { month ->
        val date = if (month == lastMonth) today else month.lastDay
        AgeOfMoneyPoint(month, date, ages.at(date))
    }
    val current = points.last()
    val before = ages.at(today.minus(1, DateTimeUnit.MONTH))
    return AgeOfMoneyReport(
        current = current,
        changeMonth = if (before != null && current.days != null) current.days - before else null,
        points = points,
        spends = ages.dates.size,
        warnings = ages.warnings,
    )
}
