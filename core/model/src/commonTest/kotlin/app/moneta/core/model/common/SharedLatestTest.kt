package app.moneta.core.model.common

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class SharedLatestTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Test
    fun `WHEN source changed between sequential first reads EXPECT fresh value`() = runTest(dispatcher) {
        // Prepare
        val source = MutableStateFlow(1)
        val shared = source.shareLatest(backgroundScope)
        shared.first()

        // Do
        source.value = 2
        val actual = shared.first()

        // Check
        val expected = 2
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two collectors subscribed EXPECT source collected once`() = runTest(dispatcher) {
        // Prepare
        var collections = 0
        val source = flow {
            collections++
            emit(1)
            awaitCancellation()
        }
        val shared = source.shareLatest(backgroundScope)

        // Do
        backgroundScope.launch { shared.toList(mutableListOf()) }
        backgroundScope.launch { shared.toList(mutableListOf()) }
        advanceUntilIdle()

        // Check
        val expected = 1
        val actual = collections
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all collectors left EXPECT source cancelled`() = runTest(dispatcher) {
        // Prepare
        val cancelled = CompletableDeferred<Unit>()
        val source = flow<Int> {
            try {
                emit(1)
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        val shared = source.shareLatest(backgroundScope)
        val collector = backgroundScope.launch { shared.toList(mutableListOf()) }
        advanceUntilIdle()

        // Do
        collector.cancel()
        advanceUntilIdle()

        // Check
        val expected = true
        val actual = cancelled.isCompleted
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN source failed EXPECT collector gets the error and next subscription restarts source`() = runTest(dispatcher) {
        // Prepare
        var collections = 0
        val source: Flow<Int> = flow {
            collections++
            if (collections == 1) throw IllegalStateException("boom")
            emit(collections)
        }
        val shared = source.shareLatest(backgroundScope)
        assertFailsWith<IllegalStateException> { shared.first() }

        // Do
        val actual = shared.first()

        // Check
        val expected = 2
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one of two collectors left and source changed EXPECT remaining collector sees new value`() = runTest(dispatcher) {
        // Prepare
        val source = MutableStateFlow(1)
        val shared = source.shareLatest(backgroundScope)
        val remaining = mutableListOf<Int>()
        backgroundScope.launch { shared.toList(remaining) }
        val leaving = backgroundScope.launch { shared.toList(mutableListOf()) }
        advanceUntilIdle()

        // Do
        leaving.cancel()
        advanceUntilIdle()
        source.value = 2
        advanceUntilIdle()

        // Check
        val expected = listOf(1, 2)
        val actual = remaining.toList()
        assertEquals(expected, actual)
    }
}
