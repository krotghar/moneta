package app.moneta.feature.widgets

import kotlin.test.Test
import kotlin.test.assertEquals

private val attempts = listOf(0L, 1L, 5L, 6L, 100L, Long.MAX_VALUE)

class RetryDelayTest {
    @Test
    fun `WHEN the attempts grow EXPECT doubling pauses capped at thirty minutes`() {
        // Prepare
        val expected = listOf(30_000L, 60_000L, 960_000L, 1_800_000L, 1_800_000L, 1_800_000L)

        // Do
        val actual = attempts.map(::retryDelayMillis)

        // Check
        assertEquals(expected, actual)
    }
}
