package app.moneta.core.model.recurring

import app.moneta.core.model.common.PeriodUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val dec1 = LocalDate(2026, 12, 1)
private val farFuture = LocalDate(2030, 12, 31)

class RecurrenceScheduleTest {

    @Test
    fun `WHEN day rule steps 30 EXPECT every thirtieth day from start`() {
        // Prepare
        val rule = RecurrenceRule(dec1, null, PeriodUnit.DAY, 30)
        val expected = listOf(dec1, LocalDate(2026, 12, 31), LocalDate(2027, 1, 30))

        // Do
        val actual = rule.dates(dec1, LocalDate(2027, 2, 15))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN week rule on Wednesday and Saturday EXPECT both days of every week`() {
        // Prepare
        val rule = RecurrenceRule(dec1, null, PeriodUnit.WEEK, 1, weekdays = setOf(DayOfWeek.SATURDAY, DayOfWeek.WEDNESDAY))
        val expected = listOf(
            LocalDate(2026, 12, 2), LocalDate(2026, 12, 5), LocalDate(2026, 12, 9), LocalDate(2026, 12, 12),
        )

        // Do
        val actual = rule.dates(dec1, LocalDate(2026, 12, 14))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start is Thursday and weekdays Wed EXPECT first date next Wednesday`() {
        // Prepare
        val rule = RecurrenceRule(LocalDate(2026, 12, 3), null, PeriodUnit.WEEK, 1, weekdays = setOf(DayOfWeek.WEDNESDAY))
        val expected = LocalDate(2026, 12, 9)

        // Do
        val actual = rule.firstDates(LocalDate(2026, 12, 3), 1).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN week rule steps 2 and starts mid week EXPECT every second week from the start week`() {
        // Prepare
        val rule = RecurrenceRule(LocalDate(2026, 12, 3), null, PeriodUnit.WEEK, 2, weekdays = setOf(DayOfWeek.WEDNESDAY))
        val expected = listOf(LocalDate(2026, 12, 16), LocalDate(2026, 12, 30))

        // Do
        val actual = rule.dates(LocalDate(2026, 12, 1), LocalDate(2027, 1, 5))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month day is 31 EXPECT last day of every month`() {
        // Prepare
        val rule = RecurrenceRule(LocalDate(2027, 1, 31), null, PeriodUnit.MONTH, 1)
        val expected = listOf(
            LocalDate(2027, 1, 31), LocalDate(2027, 2, 28), LocalDate(2027, 3, 31), LocalDate(2027, 4, 30),
        )

        // Do
        val actual = rule.dates(LocalDate(2027, 1, 1), LocalDate(2027, 4, 30))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month day is 31 in leap year EXPECT 29 February`() {
        // Prepare
        val rule = RecurrenceRule(LocalDate(2028, 1, 31), null, PeriodUnit.MONTH, 1)
        val expected = LocalDate(2028, 2, 29)

        // Do
        val actual = rule.dates(LocalDate(2028, 2, 1), LocalDate(2028, 2, 29)).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month day null EXPECT day of start date every step months`() {
        // Prepare
        val rule = RecurrenceRule(LocalDate(2026, 12, 10), null, PeriodUnit.MONTH, 3)
        val expected = listOf(LocalDate(2026, 12, 10), LocalDate(2027, 3, 10), LocalDate(2027, 6, 10))

        // Do
        val actual = rule.dates(dec1, LocalDate(2027, 6, 30))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month day is before start day in start month EXPECT first date next month`() {
        // Prepare
        val rule = RecurrenceRule(LocalDate(2026, 12, 20), null, PeriodUnit.MONTH, 1, monthDay = 10)
        val expected = LocalDate(2027, 1, 10)

        // Do
        val actual = rule.firstDates(dec1, 1).single()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year rule starts on 29 February EXPECT 28 February in common years`() {
        // Prepare
        val rule = RecurrenceRule(LocalDate(2024, 2, 29), null, PeriodUnit.YEAR, 1)
        val expected = listOf(
            LocalDate(2024, 2, 29), LocalDate(2025, 2, 28), LocalDate(2026, 2, 28),
            LocalDate(2027, 2, 28), LocalDate(2028, 2, 29),
        )

        // Do
        val actual = rule.dates(LocalDate(2024, 1, 1), LocalDate(2028, 12, 31))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN count is 3 and window is far EXPECT only first three dates`() {
        // Prepare
        val rule = RecurrenceRule(dec1, null, PeriodUnit.DAY, 1, count = 3)
        val expected = listOf(dec1, LocalDate(2026, 12, 2), LocalDate(2026, 12, 3))

        // Do
        val actual = rule.dates(dec1, farFuture)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN end date reached EXPECT it is included and later dates are not`() {
        // Prepare
        val rule = RecurrenceRule(dec1, LocalDate(2026, 12, 3), PeriodUnit.DAY, 1)
        val expected = listOf(dec1, LocalDate(2026, 12, 2), LocalDate(2026, 12, 3))

        // Do
        val actual = rule.dates(dec1, farFuture)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN window ends before start EXPECT no dates`() {
        // Prepare
        val rule = RecurrenceRule(dec1, null, PeriodUnit.MONTH, 1)
        val expected = emptyList<LocalDate>()

        // Do
        val actual = rule.dates(LocalDate(2026, 1, 1), LocalDate(2026, 11, 30))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN window starts after some dates EXPECT only dates inside it`() {
        // Prepare
        val rule = RecurrenceRule(dec1, null, PeriodUnit.DAY, 1)
        val expected = listOf(LocalDate(2026, 12, 10), LocalDate(2026, 12, 11))

        // Do
        val actual = rule.dates(LocalDate(2026, 12, 10), LocalDate(2026, 12, 11))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule has count EXPECT last date is the count-th date`() {
        // Prepare
        val rule = RecurrenceRule(dec1, null, PeriodUnit.MONTH, 1, count = 12)
        val expected = LocalDate(2027, 11, 1)

        // Do
        val actual = rule.lastDate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule has end date EXPECT last date is the last date not after it`() {
        // Prepare
        val rule = RecurrenceRule(dec1, LocalDate(2027, 2, 15), PeriodUnit.MONTH, 1)
        val expected = LocalDate(2027, 2, 1)

        // Do
        val actual = rule.lastDate()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is endless EXPECT no last date`() {
        // Prepare
        val rule = RecurrenceRule(dec1, null, PeriodUnit.MONTH, 1)

        // Do
        val actual = rule.lastDate()

        // Check
        assertNull(actual)
    }
}
