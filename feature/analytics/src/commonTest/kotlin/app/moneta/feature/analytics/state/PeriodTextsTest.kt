package app.moneta.feature.analytics.state

import app.moneta.core.analytics.AnalyticsPeriod
import app.moneta.core.designsystem.component.PeriodPick
import app.moneta.core.designsystem.format.RuDates
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

private val today = LocalDate(2026, 11, 18)

class PeriodTextsTest {

    @Test
    fun `WHEN the period is a month EXPECT its name and year`() {
        // Prepare
        val expected = "Ноябрь 2026"

        // Do
        val actual = AnalyticsPeriod.Month(YearMonth(2026, 11)).label()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the period is a quarter EXPECT a Roman number`() {
        // Prepare
        val expected = "IV квартал 2026"

        // Do
        val actual = AnalyticsPeriod.Quarter(2026, 4).label()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the period is a year EXPECT the year alone`() {
        // Prepare
        val expected = "2026"

        // Do
        val actual = AnalyticsPeriod.Year(2026).label()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a custom range is within a year EXPECT the year once`() {
        // Prepare
        val expected = "1 сен – 18 ноя 2026"

        // Do
        val actual = AnalyticsPeriod.Custom(LocalDate(2026, 9, 1), LocalDate(2026, 11, 18)).label()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a custom range crosses years EXPECT both years`() {
        // Prepare
        val expected = "19 ноя 2025 – 18 ноя 2026"

        // Do
        val actual = AnalyticsPeriod.Custom(LocalDate(2025, 11, 19), LocalDate(2026, 11, 18)).label()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the period is the current month EXPECT no next`() {
        // Prepare
        val expected = false

        // Do
        val actual = AnalyticsPeriod.Month(YearMonth(2026, 11)).canGoNext(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the next month has begun EXPECT next`() {
        // Prepare
        val expected = true

        // Do
        val actual = AnalyticsPeriod.Month(YearMonth(2026, 10)).canGoNext(today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the previous month is before the history EXPECT no previous`() {
        // Prepare
        val expected = false

        // Do
        val actual = AnalyticsPeriod.Month(YearMonth(2026, 9)).canGoPrevious(LocalDate(2026, 9, 3))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the previous month overlaps the history EXPECT previous`() {
        // Prepare
        val expected = true

        // Do
        val actual = AnalyticsPeriod.Month(YearMonth(2026, 10)).canGoPrevious(LocalDate(2026, 9, 3))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no history EXPECT no previous`() {
        // Prepare
        val expected = false

        // Do
        val actual = AnalyticsPeriod.Month(YearMonth(2026, 10)).canGoPrevious(null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a quarter goes to the sheet and back EXPECT the same quarter`() {
        // Prepare
        val expected = AnalyticsPeriod.Quarter(2025, 2)

        // Do
        val actual = AnalyticsPeriod.Quarter(2025, 2).toPick().toPeriod()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sheet picks a range EXPECT a custom period`() {
        // Prepare
        val expected = AnalyticsPeriod.Custom(LocalDate(2026, 1, 1), LocalDate(2026, 11, 18))

        // Do
        val actual = PeriodPick.Range(LocalDate(2026, 1, 1), LocalDate(2026, 11, 18)).toPeriod()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN months of one year make a range EXPECT lower-case names`() {
        // Prepare
        val expected = "май – октябрь"

        // Do
        val actual = RuDates.range(YearMonth(2026, 5), YearMonth(2026, 10))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN months of two years make a range EXPECT short names with years`() {
        // Prepare
        val expected = "дек 2025 – ноя 2026"

        // Do
        val actual = RuDates.range(YearMonth(2025, 12), YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }
}
