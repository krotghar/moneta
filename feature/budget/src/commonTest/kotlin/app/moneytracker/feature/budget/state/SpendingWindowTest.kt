package app.moneytracker.feature.budget.state

import kotlin.test.Test
import kotlin.test.assertEquals

private val operations = (1..250).toList()

class SpendingWindowTest {

    @Test
    fun `WHEN there are more operations than the limit EXPECT only the first ones`() {
        // Prepare
        val expected = (1..100).toList()

        // Do
        val actual = SpendingWindow.shown(operations, SpendingWindow.PAGE_SIZE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are fewer operations than the limit EXPECT all of them`() {
        // Prepare
        val expected = (1..7).toList()

        // Do
        val actual = SpendingWindow.shown((1..7).toList(), SpendingWindow.PAGE_SIZE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the limit is below the count EXPECT more to load`() {
        // Prepare
        val expected = true

        // Do
        val actual = SpendingWindow.hasMore(operations.size, 200)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the limit reaches the count EXPECT nothing more to load`() {
        // Prepare
        val expected = false

        // Do
        val actual = SpendingWindow.hasMore(operations.size, 300)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the next page is requested EXPECT the limit grown by a page`() {
        // Prepare
        val expected = 200

        // Do
        val actual = SpendingWindow.nextLimit(SpendingWindow.PAGE_SIZE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the limit equals the count EXPECT nothing more to load`() {
        // Prepare
        val expected = false

        // Do
        val actual = SpendingWindow.hasMore(operations.size, operations.size)

        // Check
        assertEquals(expected, actual)
    }
}
