package app.moneta.connector.tool

import app.moneta.connector.Harness
import app.moneta.connector.Reply
import app.moneta.connector.expenseTool
import app.moneta.connector.principal
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val ARGS = arrayOf("account" to "Кошелёк", "amount" to "10", "request_id" to "request-0001")
private val OTHER_ARGS = arrayOf("account" to "Кошелёк", "amount" to "20", "request_id" to "request-0001")

class ReplayTest {
    private val harness = Harness()
    private val alice = principal()
    private val tool = expenseTool()

    @BeforeTest
    fun setUp() = runBlocking { harness.seedAccount(alice) }

    @AfterTest
    fun tearDown() = runBlocking { harness.replicas.close() }

    private fun Reply.fields(vararg names: String) = names.map { json[it]?.jsonPrimitive?.content }

    @Test
    fun `WHEN the same request comes again EXPECT the previous answer marked as repeated and one record`() = runBlocking {
        // Prepare
        val first = harness.call(alice, tool, *ARGS)
        val expected = listOf<Any?>(first.fields("id", "amount") + "true", 1)

        // Do
        val repeated = harness.call(alice, tool, *ARGS)
        val actual = listOf<Any?>(repeated.fields("id", "amount", "repeated"), harness.operationCount(alice))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same request comes twice at once EXPECT one record`() = runBlocking {
        // Prepare
        val expected = 1

        // Do
        List(2) { async { harness.call(alice, tool, *ARGS) } }.awaitAll()
        val actual = harness.operationCount(alice)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the request id is reused with other arguments EXPECT an error`() = runBlocking {
        // Prepare
        harness.call(alice, tool, *ARGS)
        val expected = Reply("Этот request_id уже использован с другими параметрами; для нового действия задай новый", true)

        // Do
        val actual = harness.call(alice, tool, *OTHER_ARGS)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the request repeats after a restart EXPECT the saved record answered and not created again`() = runBlocking {
        // Prepare
        val first = harness.call(alice, tool, *ARGS)
        val restarted = Harness(harness.clock, harness.backend)
        val expected = listOf<Any?>(first.fields("id", "amount") + "true", 1)

        // Do
        val repeated = restarted.call(alice, tool, *OTHER_ARGS)
        val actual = listOf<Any?>(repeated.fields("id", "amount", "repeated"), harness.operationCount(alice))
        restarted.replicas.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the record was deleted in the app EXPECT the repeat not to create it again`() = runBlocking {
        // Prepare
        harness.call(alice, tool, *ARGS)
        harness.deleteOperation(alice)
        val restarted = Harness(harness.clock, harness.backend)
        val expected = listOf<Any?>(listOf("true", "true"), 1)

        // Do
        val repeated = restarted.call(alice, tool, *ARGS)
        val actual = listOf<Any?>(repeated.fields("deleted", "repeated"), harness.operationCount(alice))
        restarted.replicas.close()

        // Check
        assertEquals(expected, actual)
    }
}
