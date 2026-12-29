package app.moneta.sync.client

import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val synced = SyncStatus.Connected(
    familyName = null, role = null, deviceId = "tab", lastSyncAt = null, pending = 0, running = false, problem = null, rejected = 0,
)
private val offline = synced.copy(pending = 1, problem = SyncProblem.Network(null))

@OptIn(ExperimentalCoroutinesApi::class)
class UnsentRetryTest {

    private fun attempts(initial: SyncStatus, afterAttempt: (Int) -> SyncStatus): List<Long> {
        val times = mutableListOf<Long>()
        runTest {
            val status = MutableStateFlow(initial)
            backgroundScope.launch {
                retryUnsent(status, periodMillis = 30_000) {
                    times += currentTime
                    status.value = afterAttempt(times.size)
                }
            }
            advanceTimeBy(100_000)
        }
        return times
    }

    @Test
    fun `WHEN the server answers at the second attempt EXPECT no attempts after it`() {
        // Prepare
        val expected = listOf(30_000L, 60_000L)

        // Do
        val actual = attempts(offline) { if (it == 2) synced else offline }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the proxy answers for a stopped server EXPECT attempts`() {
        // Prepare
        val stopped = synced.copy(pending = 1, problem = SyncProblem.Server(502, null))
        val expected = listOf(30_000L, 60_000L, 90_000L)

        // Do
        val actual = attempts(stopped) { stopped }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing waits or the server refused EXPECT no attempts`() {
        // Prepare
        val calm = listOf(synced, synced.copy(problem = SyncProblem.Network(null)), synced.copy(pending = 1, problem = SyncProblem.Server(400, null)))
        val expected = calm.map { emptyList<Long>() }

        // Do
        val actual = calm.map { status -> attempts(status) { status } }

        // Check
        assertEquals(expected, actual)
    }
}
