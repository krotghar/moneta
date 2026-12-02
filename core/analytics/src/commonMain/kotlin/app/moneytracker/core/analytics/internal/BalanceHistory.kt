package app.moneytracker.core.analytics.internal

import kotlinx.datetime.LocalDate

/** Running sum of changes by date: [at] is the sum of every change dated on or before the day. */
internal class BalanceHistory private constructor(private val days: LongArray, private val cumulative: LongArray) {

    fun at(date: LocalDate): Long {
        val day = date.toEpochDays()
        var low = 0
        var high = days.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (days[mid] <= day) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return if (found < 0) 0L else cumulative[found]
    }

    companion object {
        /** [changes] are pairs of an epoch day and a signed amount; the order does not matter. */
        fun of(changes: List<Pair<Long, Long>>): BalanceHistory {
            val sorted = changes.sortedBy { it.first }
            val days = LongArray(sorted.size) { sorted[it].first }
            val cumulative = LongArray(sorted.size)
            var sum = 0L
            sorted.forEachIndexed { index, change ->
                sum += change.second
                cumulative[index] = sum
            }
            return BalanceHistory(days, cumulative)
        }
    }
}
