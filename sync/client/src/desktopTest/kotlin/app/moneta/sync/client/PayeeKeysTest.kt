package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.payee.PayeeId
import app.moneta.sync.client.engine.FieldRevisions
import app.moneta.sync.client.engine.Replica
import app.moneta.sync.client.engine.Stamps
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.RecordMerge
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private const val NODE = "device-a"
private const val AUTHOR = "00000000-0000-0000-0000-00000000a001"
private const val T0 = 1_900_000_000_000L
private const val FIRST = "00000000-0000-0000-0000-0000000000b1"
private const val SECOND = "00000000-0000-0000-0000-0000000000b2"
private const val THIRD = "00000000-0000-0000-0000-0000000000b3"
private val ref = ExternalRef(ExternalSource.ZENMONEY, "m-1")

/** Which payee keeps an import key claimed by several, on one device without a server. */
class PayeeKeysTest {
    private val client = TestClient("keys", T0)
    private val store = SyncStore(client.database.syncQueries)
    private val stamps = Stamps(NODE) { client.clock.millis }
    private val replica = Replica(client.database.syncQueries, client.get<SqlDriver>(), store, stamps, FieldRevisions.CURRENT) { error("No new ids for payees") }

    @AfterTest
    fun tearDown() = client.close()

    private fun <T> tx(block: () -> T): T = client.database.transactionWithResult { block() }

    private fun payee(id: String, source: Hlc, key: Hlc = source, revision: Long, value: String? = "m-1") = SyncRecord(
        EntityType.PAYEE, id,
        mapOf(
            "name" to FieldValue(JsonPrimitive("Payee $id"), Hlc(1, 0, "x")),
            "externalSource" to FieldValue(value?.let { JsonPrimitive("ZENMONEY") } ?: JsonNull, source),
            "externalId" to FieldValue(value?.let(::JsonPrimitive) ?: JsonNull, key),
            "deletedAt" to FieldValue(JsonNull, Hlc(1, 0, "x")),
        ),
        createdAt = 1, authorId = AUTHOR, revision = revision,
    )

    private fun receive(vararg records: SyncRecord) = tx {
        store.addInbox(records.toList())
        replica.applyInbox(AUTHOR, T0).skipped
    }

    private suspend fun holder() = client.payees.findByExternalRef(ref)?.id?.value?.toString()

    private fun queued(id: String) = tx { store.outbox(EntityType.PAYEE, id)?.fields }

    private fun gaveUp(stamp: Hlc) = mapOf("externalSource" to FieldValue(JsonNull, stamp), "externalId" to FieldValue(JsonNull, stamp))

    @Test
    fun `WHEN three payees claim a key EXPECT the latest holds it and the others give it up right after their own stamps`() = runBlocking {
        // Prepare
        val expected = listOf(THIRD, gaveUp(Hlc(10, 3, "a-0")), gaveUp(Hlc(20, 0, "b-0")), null)

        // Do
        receive(payee(THIRD, Hlc(30, 0, "c"), revision = 1), payee(FIRST, Hlc(10, 3, "a"), revision = 2), payee(SECOND, Hlc(20, 0, "b"), revision = 3))
        val actual = listOf(holder(), queued(FIRST), queued(SECOND), queued(THIRD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN claims come one by one in the opposite order EXPECT the same holder and the same edits`() = runBlocking {
        // Prepare
        val expected = listOf(THIRD, gaveUp(Hlc(10, 3, "a-0")), gaveUp(Hlc(20, 0, "b-0")), null)

        // Do
        receive(payee(SECOND, Hlc(20, 0, "b"), revision = 1))
        receive(payee(FIRST, Hlc(10, 3, "a"), revision = 2))
        receive(payee(THIRD, Hlc(30, 0, "c"), revision = 3))
        val actual = listOf(holder(), queued(FIRST), queued(SECOND), queued(THIRD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stamps of the claims are equal EXPECT the bigger id holds the key`() = runBlocking {
        // Prepare
        val stamp = Hlc(10, 0, "a")
        val expected = listOf(SECOND, gaveUp(Hlc(10, 0, "a-0")), null)

        // Do
        receive(payee(FIRST, stamp, revision = 1), payee(SECOND, stamp, revision = 2))
        val actual = listOf(holder(), queued(FIRST), queued(SECOND))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fields of a claim carry different stamps EXPECT the later of them decides and is given up`() = runBlocking {
        // Prepare
        val expected = listOf(FIRST, null, gaveUp(Hlc(30, 0, "b-0")))

        // Do
        receive(
            payee(FIRST, source = Hlc(10, 0, "a"), key = Hlc(40, 0, "a"), revision = 1),
            payee(SECOND, source = Hlc(30, 0, "b"), key = Hlc(20, 0, "b"), revision = 2),
        )
        val actual = listOf(holder(), queued(FIRST), queued(SECOND))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee that lost the key is renamed EXPECT only the name edited with the time of the edit`() = runBlocking {
        // Prepare
        receive(payee(FIRST, Hlc(10, 0, "a"), revision = 1), payee(SECOND, Hlc(20, 0, "b"), revision = 2))
        client.advance(10)
        val expected = gaveUp(Hlc(10, 0, "a-0")) + ("name" to FieldValue(JsonPrimitive("Renamed"), Hlc(client.clock.millis, 0, NODE)))

        // Do
        client.payees.rename(PayeeId(Uuid.parse(FIRST)), "Renamed")
        tx { replica.capture() }
        val actual = queued(FIRST)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a key handed over comes with its give-up EXPECT nothing queued`() = runBlocking {
        // Prepare
        receive(payee(FIRST, Hlc(10, 0, "a"), revision = 1), payee(SECOND, Hlc(5, 0, "a"), revision = 2, value = null))
        val expected = listOf(SECOND, null, null, emptyList<Any>())

        // Do
        val skipped = receive(payee(SECOND, Hlc(20, 1, "a"), revision = 3), payee(FIRST, Hlc(20, 0, "a"), revision = 4, value = null))
        val actual = listOf(holder(), queued(FIRST), queued(SECOND), skipped)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the claim a payee lost to turns out older EXPECT the key returned and nothing queued for it`() = runBlocking {
        // Prepare
        receive(payee(FIRST, Hlc(10, 0, "a"), revision = 1), payee(SECOND, Hlc(20, 0, "b"), revision = 2))
        val expected = listOf(FIRST, null, gaveUp(Hlc(5, 0, "b-0")))

        // Do
        // The server pulled a stamp from the future back.
        receive(payee(SECOND, Hlc(5, 0, "b"), revision = 3))
        val actual = listOf(holder(), queued(FIRST), queued(SECOND))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a queued key is stamped far ahead of the server EXPECT its stamp pulled back but above the known one`() = runBlocking {
        // Prepare
        val server = T0 - 600_000
        receive(payee(FIRST, Hlc(10, 0, "a"), revision = 1), payee(SECOND, Hlc(server + 1_000, 7, "b"), revision = 2, value = null))
        client.payees.merge(PayeeId(Uuid.parse(FIRST)), PayeeId(Uuid.parse(SECOND)))
        tx { replica.capture() }
        val counters = listOf(FIRST, SECOND).map { queued(it)!!.getValue("externalId").t.counter }
        val expected = listOf(Hlc(server, counters[0], NODE), Hlc(server + 1_001, counters[1], NODE))

        // Do
        tx { replica.pushBatch(server) }
        val actual = listOf(FIRST, SECOND).map { queued(it)!!.getValue("externalId").t }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the time of the server is not known yet EXPECT the give-up sent only after it is`() = runBlocking {
        // Prepare
        receive(payee(FIRST, Hlc(10, 0, "a"), revision = 1), payee(SECOND, Hlc(20, 0, "b"), revision = 2))
        val expected = listOf(emptyList(), listOf(FIRST))

        // Do
        val actual = listOf(null, T0).map { serverTime -> tx { replica.pushBatch(serverTime) }.map { it.id } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same device takes another key in the same millisecond EXPECT its claim wins over the give-up in either order`() {
        // Prepare
        val claim = Hlc(10, 0, "a")
        val giveUp = SyncRecord(EntityType.PAYEE, FIRST, gaveUp(Hlc(10, 0, "a-0")))
        val another = payee(FIRST, claim.copy(counter = 1), revision = 1, value = "m-2")
        val schema = EntitySchemas.of(EntityType.PAYEE)
        val expected = listOf(another.fields, another.fields)

        // Do
        val actual = listOf(RecordMerge.merge(another, giveUp, schema), RecordMerge.merge(giveUp, another, schema)).map { it.record.fields }

        // Check
        assertEquals(expected, actual)
    }
}
