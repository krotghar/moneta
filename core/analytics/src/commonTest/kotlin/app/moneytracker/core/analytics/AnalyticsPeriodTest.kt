package app.moneytracker.core.analytics

import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

private val fourthQuarter = AnalyticsPeriod.Quarter(2026, 4)
private val firstQuarter = AnalyticsPeriod.Quarter(2026, 1)
private val year2026 = AnalyticsPeriod.Year(2026)
private val tenDays = AnalyticsPeriod.Custom(LocalDate(2026, 11, 10), LocalDate(2026, 11, 19))
private val leapRange = AnalyticsPeriod.Custom(LocalDate(2024, 2, 29), LocalDate(2024, 3, 5))
private val january = AnalyticsPeriod.Month(YearMonth(2026, 1))
private val november = AnalyticsPeriod.Month(YearMonth(2026, 11))
private val october = AnalyticsPeriod.Month(YearMonth(2026, 10))
private val december = AnalyticsPeriod.Month(YearMonth(2026, 12))
private val march2027 = AnalyticsPeriod.Month(YearMonth(2027, 3))
private val february2027 = AnalyticsPeriod.Month(YearMonth(2027, 2))

class AnalyticsPeriodTest {
    @Test
    fun `WHEN quarter asked for bounds EXPECT its first day last day and last month`() {
        // Prepare
        val expected = Triple(LocalDate(2026, 10, 1), LocalDate(2026, 12, 31), YearMonth(2026, 12))

        // Do
        val actual = Triple(fourthQuarter.from, fourthQuarter.to, fourthQuarter.lastMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year asked for bounds EXPECT whole calendar year ending in December`() {
        // Prepare
        val expected = Triple(LocalDate(2026, 1, 1), LocalDate(2026, 12, 31), YearMonth(2026, 12))

        // Do
        val actual = Triple(year2026.from, year2026.to, year2026.lastMonth)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN custom range asked for last month EXPECT month of its end`() {
        // Prepare
        val expected = YearMonth(2026, 11)

        // Do
        val actual = tenDays.lastMonth

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN first quarter shifted back EXPECT last quarter of the previous year`() {
        // Prepare
        val expected = AnalyticsPeriod.Quarter(2025, 4)

        // Do
        val actual = firstQuarter.shift(-1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN january shifted back EXPECT december of the previous year`() {
        // Prepare
        val expected = AnalyticsPeriod.Month(YearMonth(2025, 12))

        // Do
        val actual = january.shift(-1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN custom range shifted back EXPECT range of the same length right before it`() {
        // Prepare
        val expected = AnalyticsPeriod.Custom(LocalDate(2026, 10, 31), LocalDate(2026, 11, 9))

        // Do
        val actual = tenDays.shift(-1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN range with 29 February asked for year ago EXPECT 28 February`() {
        // Prepare
        val expected = AnalyticsPeriod.Custom(LocalDate(2023, 2, 28), LocalDate(2023, 3, 5))

        // Do
        val actual = leapRange.yearAgo()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN current month clipped EXPECT it cut at today and partial`() {
        // Prepare
        val expected = PeriodClip(november, today, isPartial = true, isFuture = false, elapsedDays = 18, totalDays = 30)

        // Do
        val actual = november.clip(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN past month clipped EXPECT it whole and not partial`() {
        // Prepare
        val expected = PeriodClip(october, LocalDate(2026, 10, 31), isPartial = false, isFuture = false, elapsedDays = 31, totalDays = 31)

        // Do
        val actual = october.clip(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN future month clipped EXPECT no elapsed days`() {
        // Prepare
        val expected = PeriodClip(december, today, isPartial = true, isFuture = true, elapsedDays = 0, totalDays = 31)

        // Do
        val actual = december.clip(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 18th of month compared with 31-day previous month EXPECT 18th of it`() {
        // Prepare
        val expected = LocalDate(2026, 10, 18)

        // Do
        val actual = baseThrough(october, november.clip(today))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 30th of march compared with february EXPECT end of february`() {
        // Prepare
        val expected = LocalDate(2027, 2, 28)

        // Do
        val actual = baseThrough(february2027, march2027.clip(LocalDate(2027, 3, 30)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN ended period compared EXPECT the whole base`() {
        // Prepare
        val expected = LocalDate(2026, 9, 30)

        // Do
        val actual = baseThrough(AnalyticsPeriod.Month(YearMonth(2026, 9)), october.clip(today))

        // Check
        assertEquals(expected, actual)
    }
}
