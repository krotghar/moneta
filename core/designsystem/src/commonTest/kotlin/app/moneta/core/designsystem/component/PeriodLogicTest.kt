package app.moneta.core.designsystem.component

import app.moneta.core.designsystem.format.RuDates
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val today = LocalDate(2026, 11, 18)
private val leapDay = LocalDate(2028, 2, 29)
private val septemberToOctober = PeriodPick.Range(LocalDate(2026, 9, 1), LocalDate(2026, 10, 15))

class PeriodLogicTest {

    @Test
    fun `WHEN last 30 days EXPECT range of 30 days ending today`() {
        // Prepare
        val expected = PeriodPick.Range(LocalDate(2026, 10, 20), today)

        // Do
        val actual = quickRange(QuickRange.Last30Days, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last 90 days EXPECT range of 90 days ending today`() {
        // Prepare
        val expected = PeriodPick.Range(LocalDate(2026, 8, 21), today)

        // Do
        val actual = quickRange(QuickRange.Last90Days, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN year to date EXPECT range from January 1`() {
        // Prepare
        val expected = PeriodPick.Range(LocalDate(2026, 1, 1), today)

        // Do
        val actual = quickRange(QuickRange.YearToDate, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last 12 months EXPECT range from the day after the same day a year ago`() {
        // Prepare
        val expected = PeriodPick.Range(LocalDate(2025, 11, 19), today)

        // Do
        val actual = quickRange(QuickRange.Last12Months, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last 12 months from a leap day EXPECT range from March 1 of the previous year`() {
        // Prepare
        val expected = PeriodPick.Range(LocalDate(2027, 3, 1), leapDay)

        // Do
        val actual = quickRange(QuickRange.Last12Months, leapDay)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is the current one EXPECT enabled`() {
        // Do
        val actual = isMonthEnabled(YearMonth(2026, 11), today)

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN month is after the current one EXPECT disabled`() {
        // Do
        val actual = isMonthEnabled(YearMonth(2026, 12), today)

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN month is in a past year after the current month number EXPECT enabled`() {
        // Do
        val actual = isMonthEnabled(YearMonth(2025, 12), today)

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN quarter is the current one EXPECT enabled`() {
        // Do
        val actual = isQuarterEnabled(2026, 4, LocalDate(2026, 10, 1))

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN quarter is after the current one EXPECT disabled`() {
        // Do
        val actual = isQuarterEnabled(2026, 4, LocalDate(2026, 9, 30))

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN quarter is in a past year EXPECT enabled`() {
        // Do
        val actual = isQuarterEnabled(2025, 4, LocalDate(2026, 1, 1))

        // Check
        assertTrue(actual)
    }

    @Test
    fun `WHEN quarter is in a future year EXPECT disabled`() {
        // Do
        val actual = isQuarterEnabled(2027, 1, today)

        // Check
        assertFalse(actual)
    }

    @Test
    fun `WHEN from is set before to EXPECT only from changes`() {
        // Prepare
        val expected = PeriodPick.Range(LocalDate(2026, 8, 1), LocalDate(2026, 10, 15))

        // Do
        val actual = rangeWithFrom(septemberToOctober, LocalDate(2026, 8, 1), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN from is set after to EXPECT to moves to from`() {
        // Prepare
        val expected = PeriodPick.Range(LocalDate(2026, 11, 2), LocalDate(2026, 11, 2))

        // Do
        val actual = rangeWithFrom(septemberToOctober, LocalDate(2026, 11, 2), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN from is set in the future EXPECT both ends clamped to today`() {
        // Prepare
        val expected = PeriodPick.Range(today, today)

        // Do
        val actual = rangeWithFrom(septemberToOctober, LocalDate(2026, 12, 5), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN to is set in the future EXPECT to clamped to today`() {
        // Prepare
        val expected = PeriodPick.Range(LocalDate(2026, 9, 1), today)

        // Do
        val actual = rangeWithTo(septemberToOctober, LocalDate(2027, 1, 10), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN to is set before from EXPECT from moves to to`() {
        // Prepare
        val expected = PeriodPick.Range(LocalDate(2026, 8, 10), LocalDate(2026, 8, 10))

        // Do
        val actual = rangeWithTo(septemberToOctober, LocalDate(2026, 8, 10), today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date of a range field EXPECT day genitive month and year`() {
        // Prepare
        val expected = "1 сентября 2026"

        // Do
        val actual = RuDates.dayMonthYear(LocalDate(2026, 9, 1))

        // Check
        assertEquals(expected, actual)
    }
}
