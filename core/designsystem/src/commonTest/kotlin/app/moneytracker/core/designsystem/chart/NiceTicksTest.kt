package app.moneytracker.core.designsystem.chart

import kotlin.test.Test
import kotlin.test.assertEquals

class NiceTicksTest {
    @Test
    fun `WHEN month expenses up to 341 700 EXPECT hundred thousand steps from zero`() {
        // Prepare
        val expected = listOf(0L, 100_000L, 200_000L, 300_000L, 400_000L)

        // Do
        val actual = niceTicks(0, 341_700)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope expenses up to 31 000 EXPECT ten thousand steps from zero`() {
        // Prepare
        val expected = listOf(0L, 10_000L, 20_000L, 30_000L, 40_000L)

        // Do
        val actual = niceTicks(0, 31_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN maximum is exactly a round tick EXPECT it is the top tick`() {
        // Prepare
        val expected = listOf(0L, 100_000L, 200_000L, 300_000L, 400_000L, 500_000L)

        // Do
        val actual = niceTicks(0, 500_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN maximum fits in one step EXPECT at least three ticks`() {
        // Prepare
        val expected = listOf(0L, 1L, 2L)

        // Do
        val actual = niceTicks(0, 1)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN range fits quarter steps EXPECT two and a half times power steps`() {
        // Prepare
        val expected = listOf(0L, 25_000L, 50_000L, 75_000L, 100_000L, 125_000L)

        // Do
        val actual = niceTicks(0, 110_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN minimum is given EXPECT ticks start at the minimum`() {
        // Prepare
        val expected = listOf(2_300_000L, 2_500_000L, 2_700_000L, 2_900_000L, 3_100_000L)

        // Do
        val actual = niceTicks(2_300_000, 3_020_710)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN minimum is negative EXPECT zero among the ticks`() {
        // Prepare
        val expected = listOf(-10_000L, 0L, 10_000L, 20_000L)

        // Do
        val actual = niceTicks(-7_000, 20_000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all values are zero EXPECT three unit ticks`() {
        // Prepare
        val expected = listOf(0L, 1L, 2L)

        // Do
        val actual = niceTicks(0, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN maximum is small EXPECT unit sized steps`() {
        // Prepare
        val expected = listOf(0L, 1L, 2L, 3L, 4L)

        // Do
        val actual = niceTicks(0, 4)

        // Check
        assertEquals(expected, actual)
    }
}
