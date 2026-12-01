package app.moneytracker.core.model.common

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/** 23:30 on 1 December in Yerevan. */
private val lateEvening = Instant.parse("2026-12-01T19:30:00Z")

private fun TestScope.virtualClock(start: Instant) = object : Clock {
    override fun now(): Instant = start + testScheduler.currentTime.milliseconds
}

class ClockTodaySourceTest {

    @Test
    fun `WHEN midnight passes EXPECT the new date is emitted once`() = runTest {
        // Prepare
        val source = ClockTodaySource(virtualClock(lateEvening), AppCalendar.timeZone)
        val expected = listOf(LocalDate(2026, 12, 1), LocalDate(2026, 12, 2))
        val actual = mutableListOf<LocalDate>()
        backgroundScope.launch { source.observeToday().toList(actual) }

        // Do
        runCurrent()
        advanceTimeBy(2.hours)

        // Check
        assertEquals(expected, actual)
    }
}
