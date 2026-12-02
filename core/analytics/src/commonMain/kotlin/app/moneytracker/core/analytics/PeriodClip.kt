package app.moneytracker.core.analytics

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

/**
 * A period cut at today: nothing after [through] has happened yet.
 * [isPartial] — the period has not ended; [isFuture] — it has not begun.
 */
data class PeriodClip(
    val period: AnalyticsPeriod,
    val through: LocalDate,
    val isPartial: Boolean,
    val isFuture: Boolean,
    val elapsedDays: Int,
    val totalDays: Int,
)

fun AnalyticsPeriod.clip(today: LocalDate): PeriodClip {
    val through = minOf(to, today)
    val isFuture = from > today
    return PeriodClip(
        period = this,
        through = through,
        isPartial = to > today,
        isFuture = isFuture,
        elapsedDays = if (isFuture) 0 else from.daysUntil(through) + 1,
        totalDays = from.daysUntil(to) + 1,
    )
}

/**
 * The day of [base] that matches "the same ordinal day" of the clipped period: the whole base when the period has
 * ended, otherwise from the base start as many days as have passed (no further than the base end).
 */
fun baseThrough(base: AnalyticsPeriod, clip: PeriodClip): LocalDate {
    if (!clip.isPartial) return base.to
    return minOf(base.to, base.from.plus(clip.elapsedDays - 1, DateTimeUnit.DAY))
}
