package app.moneta.connector.tool

import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.balances
import app.moneta.connector.expenseTool
import app.moneta.connector.principal
import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

private const val UNCONFIRMED =
    "Не удалось подтвердить запись: она могла сохраниться. Повторите с тем же request_id — дубля не будет — или проверьте."
private const val REVOKED = "Доступ отозван в приложении. Подключите moneta заново."
private val ARGS = arrayOf("account" to "Кошелёк", "amount" to "10", "request_id" to "request-0001")
private val UNTOUCHED = mapOf("Кошелёк" to "1000.00 AMD")

class WriteCallTest {
    private val harness = Harness()
    private val alice = principal()

    @BeforeTest
    fun setUp() = runBlocking { harness.seedAccount(alice) }

    @AfterTest
    fun tearDown() = runBlocking { harness.replicas.close() }

    /** Ответ на неудачную запись, затем что видно и что дошло до сервера после следующего вызова. */
    private suspend fun outcome(reply: Reply, of: Harness = harness) =
        listOf<Any>(reply, of.listAccounts(alice).balances(), of.operationCount(alice))

    private fun failed(message: String) = listOf<Any>(Reply(message, true), UNTOUCHED, 0)

    @Test
    fun `WHEN a record is written EXPECT it on the server with the member as author and the connector as device`() = runBlocking {
        // Prepare
        val expected = listOf<Any?>(false, alice.memberId.toString(), alice)

        // Do
        val reply = harness.call(alice, expenseTool(), *ARGS)
        val record = harness.backend.records(alice.familyId, EntityType.OPERATION).single()
        val actual = listOf<Any?>(reply.isError, record.authorId, harness.backend.pushedBy[record.id])

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server rejects the record EXPECT an error and nothing sent later`() = runBlocking {
        // Prepare
        harness.backend.reject = { if (it.type == EntityType.OPERATION) RejectReason.INVALID_VALUE else null }
        val expected = failed("Сервер не принял изменение (OPERATION: INVALID_VALUE).")

        // Do
        val reply = harness.call(alice, expenseTool(), *ARGS)
        harness.backend.reject = { null }
        val actual = outcome(reply)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN push fails EXPECT the unconfirmed error and nothing sent later`() = runBlocking {
        // Prepare
        harness.backend.failPush = true
        val expected = failed(UNCONFIRMED)

        // Do
        val reply = harness.call(alice, expenseTool(), *ARGS)
        harness.backend.failPush = false
        val actual = outcome(reply)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is revoked in the middle of a call EXPECT the revoked error`() = runBlocking {
        // Prepare
        val tool = expenseTool { harness.backend.revoked += alice.deviceId }
        val expected = listOf<Any>(Reply(REVOKED, true), 0)

        // Do
        val reply = harness.call(alice, tool, *ARGS)
        val actual = listOf<Any>(reply, harness.operationCount(alice))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the call is cancelled after the local write EXPECT nothing sent later`() = runBlocking {
        // Prepare
        val written = CompletableDeferred<Unit>()
        val tool = expenseTool {
            written.complete(Unit)
            awaitCancellation()
        }
        val expected = listOf<Any>(UNTOUCHED, 0)

        // Do
        val call = launch { harness.call(alice, tool, *ARGS) }
        written.await()
        call.cancelAndJoin()
        val actual = listOf<Any>(harness.listAccounts(alice).balances(), harness.operationCount(alice))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the handler throws after the local write EXPECT an internal error and nothing sent later`() = runBlocking {
        // Prepare
        val expected = failed("Внутренняя ошибка")

        // Do
        val reply = harness.call(alice, expenseTool { error("boom") }, *ARGS)
        val actual = outcome(reply)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the handler reports an error after the local write EXPECT its text and nothing sent later`() = runBlocking {
        // Prepare
        val expected = failed("Так нельзя")

        // Do
        val reply = harness.call(alice, expenseTool { throw ToolError("Так нельзя") }, *ARGS)
        val actual = outcome(reply)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fresh data cannot be loaded EXPECT an error instead of old data`() = runBlocking {
        // Prepare
        harness.listAccounts(alice)
        harness.backend.failPull = true
        val expected = Reply("Не удалось получить свежие данные. Ничего не изменено, попробуйте ещё раз.", true)

        // Do
        val actual = harness.listAccounts(alice)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pulled records cannot be applied EXPECT a warning in the answer`() = runBlocking {
        // Prepare
        harness.call(alice, expenseTool(), *ARGS)
        harness.backend.remove(alice.familyId, EntityType.ACCOUNT)
        val fresh = Harness(harness.clock, harness.backend)
        val expected = "1 записей не удалось прочитать, цифры могут отличаться от телефона"

        // Do
        val actual = fresh.listAccounts(alice).json.getValue("warning").jsonPrimitive.content
        fresh.replicas.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a write exceeds the call limit before the push EXPECT nothing changed and nothing sent later`() = runBlocking {
        // Prepare
        val limited = Harness(harness.clock, harness.backend, timeout = 5.seconds)
        val expected = failed("Сервер занят, попробуйте позже. Ничего не изменено.")

        // Do
        val reply = limited.call(alice, expenseTool { awaitCancellation() }, *ARGS)
        val actual = outcome(reply, limited)
        limited.replicas.close()

        // Check
        assertEquals(expected, actual)
    }
}
