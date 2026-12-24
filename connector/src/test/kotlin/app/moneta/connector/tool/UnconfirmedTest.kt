package app.moneta.connector.tool

import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.balances
import app.moneta.connector.expenseTool
import app.moneta.connector.principal
import app.moneta.connector.topUpTool
import app.moneta.connector.twoExpensesTool
import app.moneta.core.model.common.DomainException
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

private const val UNCONFIRMED_SAFE =
    "Не удалось подтвердить запись: она могла сохраниться. Повторите с тем же request_id — дубля не будет — или проверьте."
private const val UNCONFIRMED_EDIT =
    "Не удалось подтвердить запись: она могла сохраниться. Проверьте текущее значение; для нового изменения нужен новый request_id."
private const val MAYBE_SAVED =
    "Прошлая попытка могла сохраниться, проверьте текущее значение; для нового изменения нужен новый request_id"
private const val NOT_SENT = "Не удалось отправить изменение. Ничего не изменено, попробуйте ещё раз."
private const val NOTHING_BUSY = "Сервер занят, попробуйте позже. Ничего не изменено."

private val ARGS = arrayOf("account" to "Кошелёк", "amount" to "10", "request_id" to "request-0001")
private val UNTOUCHED = mapOf("Кошелёк" to "1000.00 AMD")
private val TOPPED_UP_ONCE = mapOf("Кошелёк" to "1010.00 AMD")

/** Что отвечает коннектор, когда сервер не подтвердил запись, и что делает повтор с тем же `request_id`. */
class UnconfirmedTest {
    private val harness = Harness()
    private val backend = harness.backend
    private val alice = principal()

    @BeforeTest
    fun setUp() = runBlocking { harness.seedAccount(alice) }

    @AfterTest
    fun tearDown() = runBlocking { harness.replicas.close() }

    /** Сервер снова исправен. */
    private fun heal() {
        backend.failPull = false
        backend.failPush = false
        backend.afterPush = {}
        backend.reject = { null }
        backend.hangPull.clear()
    }

    private suspend fun balances() = harness.listAccounts(alice).balances()

    @Test
    fun `WHEN a call with a rejected record is cancelled EXPECT the repeat not to report success`() = runBlocking {
        // Prepare
        backend.reject = { if (it.type == EntityType.OPERATION) RejectReason.INVALID_VALUE else null }
        backend.afterPush = { backend.hangPull[it.deviceId] = CompletableDeferred() }
        val expected = listOf<Any>(true, UNTOUCHED, 0)

        // Do
        val call = launch { harness.call(alice, expenseTool(), *ARGS) }
        backend.pullStarted.await()
        call.cancelAndJoin()
        backend.hangPull.clear()
        backend.afterPush = {}
        val repeated = harness.call(alice, expenseTool(), *ARGS)
        backend.reject = { null }
        val actual = listOf<Any>(repeated.isError, balances(), harness.operationCount(alice))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only the pull after an accepted push fails EXPECT success`() = runBlocking {
        // Prepare
        backend.afterPush = { backend.failPull = true }
        val expected = listOf<Any>(false, 1)

        // Do
        val reply = harness.call(alice, expenseTool(), *ARGS)
        val actual = listOf<Any>(reply.isError, harness.operationCount(alice))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edit is accepted but the pull fails EXPECT the repeat not to apply it twice`() = runBlocking {
        // Prepare
        backend.afterPush = { backend.failPull = true }

        // Do
        harness.call(alice, topUpTool(), *ARGS)
        heal()
        harness.call(alice, topUpTool(), *ARGS)
        val expected = TOPPED_UP_ONCE
        val actual = balances()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to an edit is lost EXPECT the repeat refused and the edit applied once`() = runBlocking {
        // Prepare
        backend.afterPush = { error("lost") }
        val expected = listOf<Any>(Reply(UNCONFIRMED_EDIT, true), Reply(MAYBE_SAVED, true), TOPPED_UP_ONCE)

        // Do
        val first = harness.call(alice, topUpTool(), *ARGS)
        heal()
        val repeated = harness.call(alice, topUpTool(), *ARGS)
        val actual = listOf<Any>(first, repeated, balances())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the answer to a created record is lost EXPECT the repeat to succeed with one record`() = runBlocking {
        // Prepare
        backend.afterPush = { error("lost") }
        val expected = listOf<Any>(Reply(UNCONFIRMED_SAFE, true), false, 1)

        // Do
        val first = harness.call(alice, expenseTool(), *ARGS)
        heal()
        val repeated = harness.call(alice, expenseTool(), *ARGS)
        val actual = listOf<Any>(first, repeated.isError, harness.operationCount(alice))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the push of a created record fails EXPECT the repeat to create it`() = runBlocking {
        // Prepare
        backend.failPush = true
        val expected = listOf<Any>(Reply(UNCONFIRMED_SAFE, true), false, 1)

        // Do
        val first = harness.call(alice, expenseTool(), *ARGS)
        heal()
        val repeated = harness.call(alice, expenseTool(), *ARGS)
        val actual = listOf<Any>(first, repeated.isError, harness.operationCount(alice))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edit is cancelled after the push EXPECT the repeat refused and the edit applied once`() = runBlocking {
        // Prepare
        backend.afterPush = { backend.hangPull[it.deviceId] = CompletableDeferred() }
        val expected = listOf<Any>(Reply(MAYBE_SAVED, true), TOPPED_UP_ONCE)

        // Do
        val call = launch { harness.call(alice, topUpTool(), *ARGS) }
        backend.pullStarted.await()
        call.cancelAndJoin()
        heal()
        val repeated = harness.call(alice, topUpTool(), *ARGS)
        val actual = listOf<Any>(repeated, balances())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the time runs out after the push EXPECT the answer that it might be saved`() = runBlocking {
        // Prepare
        val limited = Harness(harness.clock, backend, timeout = 5.seconds)
        limited.listAccounts(alice)
        backend.afterPush = { backend.hangPull[it.deviceId] = CompletableDeferred() }
        val expected = Reply(UNCONFIRMED_EDIT, true)

        // Do
        val actual = limited.call(alice, topUpTool(), *ARGS)
        heal()
        limited.replicas.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the pull before the push fails EXPECT nothing changed and the repeat to apply the edit`() = runBlocking {
        // Prepare
        val tool = topUpTool { backend.failPull = true }
        val expected = listOf<Any>(Reply(NOT_SENT, true), false, TOPPED_UP_ONCE)

        // Do
        val first = harness.call(alice, tool, *ARGS)
        heal()
        val repeated = harness.call(alice, topUpTool(), *ARGS)
        val actual = listOf<Any>(first, repeated.isError, balances())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server rejects an edit EXPECT the repeat to be tried again`() = runBlocking {
        // Prepare
        backend.reject = { RejectReason.INVALID_VALUE }
        val expected = listOf<Any>(true, false, TOPPED_UP_ONCE)

        // Do
        val first = harness.call(alice, topUpTool(), *ARGS)
        heal()
        val repeated = harness.call(alice, topUpTool(), *ARGS)
        val actual = listOf<Any>(first.isError, repeated.isError, balances())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a part of the records is rejected EXPECT the repeat not to report success`() = runBlocking {
        // Prepare
        var operations = 0
        backend.reject = { if (it.type == EntityType.OPERATION && ++operations == 2) RejectReason.INVALID_VALUE else null }
        val args = arrayOf("account" to "Кошелёк", "request_id" to "request-0001")
        val expected = listOf<Any>(Reply(MAYBE_SAVED, true), 1)

        // Do
        harness.call(alice, twoExpensesTool(), *args)
        heal()
        val repeated = harness.call(alice, twoExpensesTool(), *args)
        val actual = listOf<Any>(repeated, harness.operationCount(alice))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the time runs out while loading EXPECT nothing changed`() = runBlocking {
        // Prepare
        val limited = Harness(harness.clock, backend, timeout = 2.seconds)
        backend.hangPull[alice.deviceId] = CompletableDeferred()
        val expected = Reply(NOTHING_BUSY, true)

        // Do
        val actual = limited.call(alice, expenseTool(), *ARGS)
        heal()
        limited.replicas.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the time runs out in the queue EXPECT nothing changed`() = runBlocking {
        // Prepare
        val limited = Harness(harness.clock, backend, timeout = 2.seconds)
        val release = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val busy = launch {
            limited.replicas.use(alice) {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        val expected = Reply(NOTHING_BUSY, true)

        // Do
        val actual = limited.call(alice, expenseTool(), *ARGS)
        release.complete(Unit)
        busy.join()
        limited.replicas.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the repository refuses EXPECT the reason in Russian without ids`() = runBlocking {
        // Prepare
        val id = "0b7f3c1e-1111-4222-8333-944445555666"
        val refusals = listOf(
            DomainException.NotFound("Account", id),
            DomainException.InvalidInput("Amount must be positive: 0"),
            DomainException.Conflict("Account $id is referenced by live operations"),
        )
        val expected = listOf(
            Reply("Запись не найдена: возможно, её уже удалили. Ничего не изменено.", true),
            Reply("Приложение не принимает такое значение. Ничего не изменено.", true),
            Reply("Изменение противоречит связанным записям. Ничего не изменено.", true),
        )

        // Do
        val actual = refusals.mapIndexed { index, refusal ->
            harness.call(
                alice, expenseTool { throw refusal },
                "account" to "Кошелёк", "amount" to "10", "request_id" to "request-000$index",
            )
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the repeat of a lost record cannot load data EXPECT not to say that nothing changed`() = runBlocking {
        // Prepare
        backend.afterPush = { error("lost") }
        harness.call(alice, expenseTool(), *ARGS)
        backend.afterPush = {}
        backend.failPull = true
        val expected = Reply(UNCONFIRMED_SAFE, true)

        // Do
        val actual = harness.call(alice, expenseTool(), *ARGS)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the request id is claimed and not finished EXPECT the second claim to see it running`() {
        // Prepare
        val guard = ReplayGuard(harness.clock)
        val args = JsonObject(emptyMap())
        guard.claim(alice, "tool", "request-0001", args)
        val expected = Claim.Running

        // Do
        val actual = guard.claim(alice, "tool", "request-0001", args)

        // Check
        assertEquals<Claim>(expected, actual)
    }

    /** Повтор выполненного вызова, не дождавшийся своей очереди: первый вызов прошёл, реплика занята. */
    private suspend fun queuedRepeat(vararg repeat: Pair<String, String>): Reply = coroutineScope {
        val limited = Harness(harness.clock, backend, timeout = 5.seconds)
        limited.call(alice, expenseTool(), *ARGS)
        val release = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        val busy = launch {
            limited.replicas.use(alice) {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        val reply = limited.call(alice, expenseTool(), *repeat)
        release.complete(Unit)
        busy.join()
        limited.replicas.close()
        reply
    }

    @Test
    fun `WHEN the repeat of a done call runs out of time in the queue EXPECT the saved answer`() = runBlocking {
        // Prepare
        val expected = listOf<Any?>(false, "10.00 AMD", "true")

        // Do
        val reply = queuedRepeat(*ARGS)
        val actual = listOf<Any?>(
            reply.isError,
            reply.takeUnless { it.isError }?.json?.get("amount")?.jsonPrimitive?.content,
            reply.takeUnless { it.isError }?.json?.get("repeated")?.jsonPrimitive?.content,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a used request id with other arguments runs out of time in the queue EXPECT the error about it`() = runBlocking {
        // Prepare
        val expected = Reply("Этот request_id уже использован с другими параметрами; для нового действия задай новый", true)

        // Do
        val actual = queuedRepeat("account" to "Кошелёк", "amount" to "20", "request_id" to "request-0001")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the time runs out behind the first loading of another EXPECT nothing changed and the repeat to write once`() = runBlocking {
        // Prepare
        val limited = Harness(harness.clock, backend, timeout = 2.seconds)
        val bob = principal()
        backend.hangPull[bob.deviceId] = CompletableDeferred()
        val loading = launch { limited.replicas.use(bob) { it.refresh() } }
        backend.pullStarted.await()
        val expected = listOf<Any>(Reply(NOTHING_BUSY, true), 0, false, 1)

        // Do
        val waited = limited.call(alice, expenseTool(), *ARGS)
        val afterTimeout = harness.operationCount(alice)
        loading.cancelAndJoin()
        heal()
        val repeated = limited.call(alice, expenseTool(), *ARGS)
        val actual = listOf<Any>(waited, afterTimeout, repeated.isError, harness.operationCount(alice))
        limited.replicas.close()

        // Check
        assertEquals(expected, actual)
    }
}
