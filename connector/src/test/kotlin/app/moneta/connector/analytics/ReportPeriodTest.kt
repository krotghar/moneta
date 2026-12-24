package app.moneta.connector.analytics

import app.moneta.core.analytics.AnalyticsPeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

private val TODAY = LocalDate(2030, 5, 17)

class ReportPeriodTest {
    @Test
    fun `WHEN dates are a calendar period, whole or up to today EXPECT that period, otherwise a custom one`() {
        // Prepare
        val cases = listOf(
            LocalDate(2030, 2, 1) to LocalDate(2030, 2, 28), LocalDate(2030, 5, 1) to TODAY, LocalDate(2030, 5, 1) to LocalDate(2030, 5, 31),
            LocalDate(2030, 1, 1) to LocalDate(2030, 3, 31), LocalDate(2030, 4, 1) to TODAY, LocalDate(2029, 1, 1) to LocalDate(2029, 12, 31),
            LocalDate(2030, 1, 1) to TODAY, LocalDate(2030, 2, 1) to TODAY, LocalDate(2030, 5, 2) to TODAY,
        )
        val expected = listOf(
            AnalyticsPeriod.Month(YearMonth(2030, 2)), AnalyticsPeriod.Month(YearMonth(2030, 5)), AnalyticsPeriod.Month(YearMonth(2030, 5)),
            AnalyticsPeriod.Quarter(2030, 1), AnalyticsPeriod.Quarter(2030, 2), AnalyticsPeriod.Year(2029),
            AnalyticsPeriod.Year(2030), AnalyticsPeriod.Custom(LocalDate(2030, 2, 1), TODAY), AnalyticsPeriod.Custom(LocalDate(2030, 5, 2), TODAY),
        )

        // Do
        val actual = cases.map { (from, to) -> periodOf(from, to, TODAY) }

        // Check
        assertEquals(expected, actual)
    }
}
