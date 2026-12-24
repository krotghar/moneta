package app.moneta.connector.replica

import app.moneta.connector.FakeBackend
import app.moneta.connector.TestClock
import app.moneta.connector.principal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val TIMEOUT = 30.seconds

class ReplicasTest {
    private val clock = TestClock()
    private val backend = FakeBackend(clock)
    private val pools = mutableListOf<Replicas>()
    private val alice = principal()
    private val bob = principal()
    private val carol = principal()

    private fun pool(max: Int = 4, loadTimeout: Duration = 60.seconds) =
        Replicas(backend, clock, max, idle = 10.minutes, loadTimeout).also { pools += it }

    private suspend fun Replicas.warm(principal: app.moneta.connector.ConnectorPrincipal): Replica =
        use(principal) { it.also { replica -> replica.refresh() } }

    @AfterTest
    fun tearDown() = runBlocking { pools.forEach { it.close() } }

    @Test
    fun `WHEN the same principal calls again EXPECT the same replica`() = runBlocking {
        // Prepare
        val replicas = pool()
        val expected = replicas.warm(alice)

        // Do
        val actual = replicas.warm(alice)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a replica was idle long enough EXPECT it closed and the recent one kept`() = runBlocking {
        // Prepare
        val replicas = pool()
        val old = replicas.warm(alice)
        clock.millis += 9.minutes.inWholeMilliseconds
        val recent = replicas.warm(bob)
        clock.millis += 1.minutes.inWholeMilliseconds
        val expected = listOf(true, false)

        // Do
        replicas.evictIdle()
        val actual = listOf(old.closed, recent.closed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the limit is reached EXPECT the least recently used replica evicted`() = runBlocking {
        // Prepare
        val replicas = pool(max = 2)
        val first = replicas.warm(alice)
        clock.millis += 1_000
        val second = replicas.warm(bob)
        clock.millis += 1_000
        replicas.warm(alice)
        clock.millis += 1_000
        val expected = listOf(false, true)

        // Do
        replicas.warm(carol)
        val actual = listOf(first.closed, second.closed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every replica is busy EXPECT the next call to wait and the busy one not evicted`() = runBlocking {
        // Prepare
        val replicas = pool(max = 1)
        val release = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Replica>()
        val busy = launch {
            replicas.use(alice) {
                it.refresh()
                entered.complete(it)
                release.await()
            }
        }
        val first = entered.await()
        val events = CopyOnWriteArrayList<String>()
        val expected = listOf("busy closed: false", "first released", "second entered")

        // Do
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { replicas.use(bob) { events += "second entered" } }
        events += "busy closed: ${first.closed}"
        events += "first released"
        release.complete(Unit)
        withTimeout(TIMEOUT) {
            busy.join()
            waiting.await()
        }
        val actual = events.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one principal calls in parallel EXPECT the calls not to overlap`() = runBlocking(Dispatchers.Default) {
        // Prepare
        val replicas = pool()
        val events = CopyOnWriteArrayList<String>()
        val expected = List(8) { listOf("in", "out") }.flatten()

        // Do
        List(8) {
            launch {
                replicas.use(alice) { replica ->
                    events += "in"
                    replica.refresh()
                    events += "out"
                }
            }
        }.forEach { it.join() }
        val actual = events.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pool is closed during a call EXPECT the busy replica closed after it returns`() = runBlocking {
        // Prepare
        val replicas = pool()
        val release = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Replica>()
        val busy = launch {
            replicas.use(alice) {
                it.refresh()
                entered.complete(it)
                release.await()
            }
        }
        val replica = entered.await()
        val expected = listOf(false, true)

        // Do
        replicas.close()
        val whileBusy = replica.closed
        release.complete(Unit)
        busy.join()
        val actual = listOf(whileBusy, replica.closed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sync of one replica hangs EXPECT the sync of another to finish`() = runBlocking {
        // Prepare
        val replicas = pool()
        replicas.warm(alice)
        replicas.warm(bob)
        val release = CompletableDeferred<Unit>()
        backend.hangPull[alice.deviceId] = release
        val hanging = launch(Dispatchers.Default) { replicas.warm(alice) }
        backend.pullStarted.await()
        val expected = false

        // Do
        val actual = withTimeout(TIMEOUT) { replicas.warm(bob) }.closed
        release.complete(Unit)
        hanging.join()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one replica syncs twice at once EXPECT its syncs to go one after another`() = runBlocking(Dispatchers.Default) {
        // Prepare
        val replicas = pool()
        backend.pullDelayMillis = 100
        val expected = 1

        // Do
        replicas.use(alice) { replica ->
            replica.refresh()
            List(2) { launch { replica.refresh() } }.forEach { it.join() }
        }
        val actual = backend.maxParallelPulls.get()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the revocation check fails EXPECT the replica kept`() = runBlocking {
        // Prepare
        val replicas = pool()
        val replica = replicas.warm(alice)
        backend.failFamily = true
        val expected = false

        // Do
        replicas.evictRevoked()
        val actual = replica.closed

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is revoked during a call EXPECT the busy replica left alone`() = runBlocking {
        // Prepare
        val replicas = pool()
        replicas.warm(alice)
        val expected = false

        // Do
        val actual = replicas.use(alice) {
            backend.revoked += alice.deviceId
            replicas.evictRevoked()
            it.closed
        }

        // Check
        assertEquals(expected, actual)
    }

    // Первая загрузка данных

    @Test
    fun `WHEN participants come for the first time together EXPECT their data loaded one by one`() = runBlocking(Dispatchers.Default) {
        // Prepare
        val replicas = pool()
        backend.pullDelayMillis = 50
        val expected = 1

        // Do
        List(4) { principal() }.map { launch { replicas.warm(it) } }.forEach { it.join() }
        val actual = backend.maxParallelPullsOfAll.get()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first loading of one hangs EXPECT a loaded participant not to wait`() = runBlocking {
        // Prepare
        val replicas = pool()
        val expected = replicas.warm(bob)
        val hanging = hangLoading(replicas)

        // Do
        val actual = withTimeout(TIMEOUT) { replicas.warm(bob) }
        hanging.cancelAndJoin()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first loading of one hangs too long EXPECT it fails and the next one loads`() = runBlocking {
        // Prepare
        val replicas = pool(loadTimeout = 500.milliseconds)
        backend.hangPull[alice.deviceId] = CompletableDeferred()
        val hanging = async(Dispatchers.Default) { runCatching { replicas.warm(alice) }.exceptionOrNull() is RefreshFailedException }
        backend.pullStarted.await()
        val expected = true to false

        // Do
        val actual = withTimeout(TIMEOUT) {
            val next = replicas.warm(bob)
            hanging.await() to next.closed
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the first loading of one fails or is cancelled EXPECT the waiting one loads`() = runBlocking {
        // Prepare
        val endings = listOf<suspend (Job) -> Unit>(
            { backend.hangPull.getValue(alice.deviceId).completeExceptionally(IllegalStateException("pull failed")) },
            { it.cancelAndJoin() },
        )
        val expected = listOf(false, false)

        // Do
        val actual = endings.map { end ->
            val replicas = pool()
            val hanging = hangLoading(replicas)
            val waiting = async(start = CoroutineStart.UNDISPATCHED) { replicas.warm(bob) }
            end(hanging)
            withTimeout(TIMEOUT) { waiting.await() }.closed
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a call waiting for the first loading is cancelled EXPECT the next one loads`() = runBlocking {
        // Prepare
        val replicas = pool()
        val hanging = hangLoading(replicas)
        val expected = false

        // Do
        val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { replicas.warm(bob) }
        val next = async(start = CoroutineStart.UNDISPATCHED) { replicas.warm(carol) }
        cancelled.cancelAndJoin()
        hanging.cancelAndJoin()
        val actual = withTimeout(TIMEOUT) { next.await() }.closed

        // Check
        assertEquals(expected, actual)
    }

    /** Вызов alice, зависший на первой загрузке. */
    private suspend fun CoroutineScope.hangLoading(replicas: Replicas): Job {
        val started = CompletableDeferred<Unit>()
        backend.hangPull[alice.deviceId] = CompletableDeferred()
        backend.onHang = { started.complete(Unit) }
        return launch(Dispatchers.Default) { runCatching { replicas.warm(alice) } }.also { started.await() }
    }
}
