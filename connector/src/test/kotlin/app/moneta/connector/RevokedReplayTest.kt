package app.moneta.connector

import app.moneta.connector.tool.Claim
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

private val REVOKED = Reply("Доступ отозван в приложении. Подключите moneta заново.", true)
private const val TOOL = "add_expense"

private fun args(requestId: String) = arrayOf("account" to "Кошелёк", "amount" to "10", "request_id" to requestId)

/** Что остаётся от прошлых вызовов после отзыва: сохранённый ответ отдаётся повтору без обращения к серверу. */
class RevokedReplayTest {
    private val harness = Harness()
    private val alice = principal()

    @BeforeTest
    fun setUp() = runBlocking { harness.seedAccount(alice) }

    @AfterTest
    fun tearDown() = runBlocking { harness.replicas.close() }

    private suspend fun call(principal: ConnectorPrincipal = alice, requestId: String = "request-0001") =
        harness.call(principal, expenseTool(), *args(requestId))

    private suspend fun sweep() = dropRevoked(harness.replicas, harness.replay)

    private fun Reply.repeated() = if (isError) text else json["repeated"]?.jsonPrimitive?.content

    @Test
    fun `WHEN the device is revoked EXPECT its saved answer forgotten`() = runBlocking {
        // Prepare
        call()
        harness.backend.revoked += alice.deviceId
        val expected = REVOKED

        // Do
        sweep()
        val actual = call()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the replica left for being idle before the revocation EXPECT the saved answer forgotten too`() = runBlocking {
        // Prepare
        call()
        harness.clock.millis += 11.minutes.inWholeMilliseconds
        harness.replicas.evictIdle()
        harness.backend.revoked += alice.deviceId
        val expected = REVOKED

        // Do
        sweep()
        val actual = call()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one of two connections of a member is revoked EXPECT the other one still protected`() = runBlocking {
        // Prepare
        val second = ConnectorPrincipal(alice.familyId, alice.memberId, UUID.randomUUID())
        call()
        call(second, "request-0002")
        harness.backend.revoked += alice.deviceId
        val expected = listOf<Any?>(REVOKED, "true")

        // Do
        sweep()
        val actual = listOf<Any?>(call(), call(second, "request-0002").repeated())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the revocation check fails EXPECT nothing forgotten`() = runBlocking {
        // Prepare
        call()
        harness.backend.failFamily = true
        val expected = "true"

        // Do
        sweep()
        val actual = call().repeated()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is revoked during a call EXPECT the running call still claimed`() = runBlocking {
        // Prepare
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val tool = expenseTool {
            started.complete(Unit)
            release.await()
        }
        val call = async { harness.call(alice, tool, *args("request-0001")) }
        started.await()
        harness.backend.revoked += alice.deviceId
        val significant = JsonObject(mapOf("account" to JsonPrimitive("Кошелёк"), "amount" to JsonPrimitive("10")))
        val expected: Claim = Claim.Running

        // Do
        sweep()
        val actual = harness.replay.peek(alice.memberId, TOOL, "request-0001", significant)
        release.complete(Unit)
        call.await()

        // Check
        assertEquals(expected, actual)
    }
}
