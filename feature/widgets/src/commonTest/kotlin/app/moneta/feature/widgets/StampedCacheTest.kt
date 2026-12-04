package app.moneta.feature.widgets

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class StampedCacheTest {
    @Test
    fun `WHEN several compositions ask for the same stamp EXPECT one load`() = runTest {
        // Prepare
        var loads = 0
        val gate = CompletableDeferred<Unit>()
        val cache = StampedCache<String>(backgroundScope, ttlMillis = 10_000, now = { 0L })
        val load: suspend () -> String = {
            loads++
            gate.await()
            "data"
        }
        val expected = 1

        // Do
        val askers = List(6) { async { cache.get(stamp = 5L, load = load) } }
        gate.complete(Unit)
        askers.forEach { it.await() }
        val actual = loads

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the stamp changes EXPECT a new load`() = runTest {
        // Prepare
        var loads = 0
        val cache = StampedCache<Int>(backgroundScope, ttlMillis = 10_000, now = { 0L })
        val expected = listOf(1, 2)

        // Do
        val actual = listOf(cache.get(1L) { ++loads }, cache.get(2L) { ++loads })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same stamp is asked again within the lifetime EXPECT the first value`() = runTest {
        // Prepare
        var loads = 0
        val cache = StampedCache<Int>(backgroundScope, ttlMillis = 10_000, now = { 9_999L })
        val expected = listOf(1, 1)

        // Do
        val actual = listOf(cache.get(1L) { ++loads }, cache.get(1L) { ++loads })

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same stamp is asked again after the lifetime EXPECT a fresh load`() = runTest {
        // Prepare
        var loads = 0
        var time = 0L
        val cache = StampedCache<Int>(backgroundScope, ttlMillis = 10_000, now = { time })
        val expected = listOf(1, 2)

        // Do
        val first = cache.get(1L) { ++loads }
        time = 10_000L
        val actual = listOf(first, cache.get(1L) { ++loads })

        // Check
        assertEquals(expected, actual)
    }
}
