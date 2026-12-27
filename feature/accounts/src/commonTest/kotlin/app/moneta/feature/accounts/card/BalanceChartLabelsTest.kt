package app.moneta.feature.accounts.card

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals

class BalanceChartLabelsTest {

    @Test
    fun `WHEN the first month has one point EXPECT the next month labelled in its place and every later one`() {
        // Prepare: every two weeks up to 1 December, the first point is 16 June
        val points = (12 downTo 0).map { BalancePoint(LocalDate(2026, 12, 1).minus(it * 14, DateTimeUnit.DAY), 0) }
        val expected = listOf("июн", "июл", "авг", "сен", "окт", "ноя", "дек")

        // Do
        val actual = monthLabels(points).map { it.text }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the next month starts right after the first point EXPECT the first label dropped`() {
        // Prepare
        val points = listOf(LocalDate(2026, 10, 30), LocalDate(2026, 11, 13), LocalDate(2026, 11, 27)).map { BalancePoint(it, 0) }
        val expected = listOf(1 to "ноя")

        // Do
        val actual = monthLabels(points).map { it.index to it.text }

        // Check
        assertEquals(expected, actual)
    }
}
