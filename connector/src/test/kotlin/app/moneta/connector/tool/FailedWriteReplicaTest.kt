package app.moneta.connector.tool

import app.moneta.connector.Harness
import app.moneta.connector.balances
import app.moneta.connector.expenseTool
import app.moneta.connector.principal
import app.moneta.core.model.common.DomainException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val ARGS = arrayOf("account" to "Кошелёк", "amount" to "10", "request_id" to "request-0001")

/** Остаётся ли реплика в пуле после неудачной записи: выброшенная собирается заново и потому холодная. */
class FailedWriteReplicaTest {
    private val harness = Harness()
    private val alice = principal()

    @BeforeTest
    fun setUp() = runBlocking { harness.seedAccount(alice) }

    @AfterTest
    fun tearDown() = runBlocking { harness.replicas.close() }

    private suspend fun isCold() = harness.replicas.use(alice) { it.cold }

    @Test
    fun `WHEN the account is not found EXPECT the replica kept`() = runBlocking {
        // Prepare
        val expected = listOf(true, false)

        // Do
        val reply = harness.call(alice, expenseTool(), "account" to "Нет такого", "amount" to "10", "request_id" to "request-0001")
        val actual = listOf(reply.isError, isCold())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the repository refuses before any change EXPECT the replica kept`() = runBlocking {
        // Prepare
        val tool = writeTool("refuse", "Отказ", "Тестовый отказ", destructive = false, input = {}) {
            throw DomainException.Conflict("refused")
        }
        val expected = listOf(true, false)

        // Do
        val reply = harness.call(alice, tool, "request_id" to "request-0001")
        val actual = listOf(reply.isError, isCold())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the handler fails after a local change EXPECT the replica dropped and the change gone`() = runBlocking {
        // Prepare
        val expected = listOf<Any>(true, mapOf("Кошелёк" to "1000.00 AMD"))

        // Do
        harness.call(alice, expenseTool { throw ToolError("Так нельзя") }, *ARGS)
        val actual = listOf<Any>(isCold(), harness.listAccounts(alice).balances())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a call is cancelled before any change EXPECT the replica dropped`() = runBlocking {
        // Prepare
        val started = CompletableDeferred<Unit>()
        val tool = writeTool("wait", "Ожидание", "Тестовое ожидание", destructive = false, input = {}) {
            started.complete(Unit)
            awaitCancellation()
            buildJsonObject { }
        }
        val expected = true

        // Do
        val call = launch { harness.call(alice, tool, "request_id" to "request-0001") }
        started.await()
        call.cancelAndJoin()
        val actual = isCold()

        // Check
        assertEquals(expected, actual)
    }
}
