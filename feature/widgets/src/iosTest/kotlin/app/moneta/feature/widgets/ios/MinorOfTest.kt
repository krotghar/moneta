package app.moneta.feature.widgets.ios

import kotlin.test.Test
import kotlin.test.assertEquals

class MinorOfTest {
    @Test
    fun `WHEN the sum is a price EXPECT its minor units without a loss`() {
        // Prepare
        val expected = listOf<Long?>(240_000, 1_099, 29, 1_005, 5)

        // Do
        val actual = listOf(minorOf(2_400.0, 2), minorOf(10.99, 2), minorOf(0.29, 2), minorOf(10.049999999999999, 2), minorOf(5.0, 0))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sum is not a price EXPECT nothing`() {
        // Do
        val actual = listOf(0.0, -5.0, 0.001, 1e15, Double.NaN, Double.POSITIVE_INFINITY).map { minorOf(it, 2) }

        // Check
        assertEquals(List(6) { null }, actual)
    }
}
