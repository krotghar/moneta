package app.moneytracker.core.model.common

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** The app calendar: dates of operations, «today» and rate dates are Yerevan dates. */
object AppCalendar {
    val timeZone: TimeZone = TimeZone.of("Asia/Yerevan")
}

/**
 * The current date of the app calendar. Operations dated after it are planned: they count neither in balances
 * nor in the budget until their date comes.
 */
fun interface TodaySource {
    /** Emits the current date and then each new date when the day changes. */
    fun observeToday(): Flow<LocalDate>
}

/**
 * Checks the date every [checkEvery] instead of sleeping until midnight: a delay may stall while the device sleeps,
 * and the clock may be changed by the user.
 */
class ClockTodaySource(
    private val clock: Clock,
    private val timeZone: TimeZone,
    private val checkEvery: Duration = 1.minutes,
) : TodaySource {
    override fun observeToday(): Flow<LocalDate> = flow {
        while (true) {
            emit(clock.todayIn(timeZone))
            delay(checkEvery)
        }
    }.distinctUntilChanged()
}
