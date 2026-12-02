package app.moneytracker.feature.analytics.ui

import app.moneytracker.core.analytics.AnalyticsPeriod
import app.moneytracker.core.navigation.AnalyticsOpsRoute
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class OpsParamsTest {

    @Test
    fun `WHEN the route gives a whole month EXPECT that month as the period`() {
        // Prepare
        val route = AnalyticsOpsRoute(from = "2026-11-01", to = "2026-11-30")
        val expected = AnalyticsPeriod.Month(YearMonth(2026, 11))

        // Do
        val actual = route.toParams().range

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the route gives part of a month EXPECT a custom range`() {
        // Prepare
        val route = AnalyticsOpsRoute(from = "2026-11-01", to = "2026-11-18")
        val expected = AnalyticsPeriod.Custom(LocalDate(2026, 11, 1), LocalDate(2026, 11, 18))

        // Do
        val actual = route.toParams().range

        // Check
        assertEquals(expected, actual)
    }
}
