package app.moneta.server

import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.SyncPaths
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.RecordMerge
import app.moneta.sync.protocol.merge.SyncRecord
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID
import kotlin.test.assertEquals

/**
 * S4 сквозь HTTP: два устройства правят офлайн и синхронизируются в неудобном порядке.
 * Работает против любого клиента (встроенный тестовый сервер или живой сервер в smoke-тесте).
 */
class TwoDevicesScenario(private val client: HttpClient, private val bootstrapSecret: String) {

    private fun id(n: Long) = UUID(1, n).toString()
    private val op1 = id(1)
    private val op2 = id(2)
    private val op3 = id(3)
    private val category = id(10)
    private val account = id(11)
    private val allocationKey = "${id(10)}|2030-05"

    private fun v(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is Long -> JsonPrimitive(value)
        else -> JsonPrimitive(value.toString())
    }

    private fun shape(kind: String, outAcc: String?, outAmount: Long?, inAcc: String?, inAmount: Long?, cat: String?, t: Hlc) = mapOf(
        "kind" to FieldValue(v(kind), t),
        "outcomeAccountId" to FieldValue(v(outAcc), t),
        "outcomeAmount" to FieldValue(v(outAmount), t),
        "incomeAccountId" to FieldValue(v(inAcc), t),
        "incomeAmount" to FieldValue(v(inAmount), t),
        "categoryId" to FieldValue(v(cat), t),
        "payeeId" to FieldValue(JsonNull, t),
        "originalAmount" to FieldValue(JsonNull, t),
        "originalCurrency" to FieldValue(JsonNull, t),
        "conversionSource" to FieldValue(JsonNull, t),
    )

    private fun operation(id: String, fields: Map<String, FieldValue>) =
        SyncRecord(EntityType.OPERATION, id, fields, createdAt = 1_000, authorId = "scenario")

    private suspend fun push(token: String, records: List<SyncRecord>): PushResponse = client.post(SyncPaths.PUSH) {
        bearer(token)
        contentType(ContentType.Application.Json)
        setBody(PushRequest(records))
    }.body()

    private suspend fun pullAll(token: String): List<SyncRecord> {
        val all = mutableListOf<SyncRecord>()
        var after = 0L
        do {
            val page: PullResponse = client.get("${SyncPaths.PULL}?after=$after&limit=200") { bearer(token) }.body()
            all += page.records
            after = page.after
        } while (page.hasMore)
        return all
    }

    /** Локальная копия устройства: свои правки и страницы pull применяются тем же `RecordMerge`, что на сервере. */
    private class Replica {
        val records = mutableMapOf<String, SyncRecord>()
        var after = 0L

        fun apply(record: SyncRecord) {
            val merged = RecordMerge.merge(records[record.id], record, EntitySchemas.of(record.type)).record
            records[record.id] = merged
        }

        fun fields(): Map<String, Map<String, FieldValue>> = records.mapValues { it.value.fields }
    }

    private suspend fun pullInto(replica: Replica, token: String) {
        do {
            val page: PullResponse = client.get("${SyncPaths.PULL}?after=${replica.after}&limit=200") { bearer(token) }.body()
            page.records.forEach(replica::apply)
            replica.after = page.after
        } while (page.hasMore)
    }

    suspend fun run() {
        val owner = client.createFamily(bootstrapSecret)
        val ownerNode = owner.deviceId
        val base = System.currentTimeMillis() - 3_600_000
        val t0 = Hlc(base, 0, ownerNode)

        // S6: первая заливка двумя пачками, больше 500 записей.
        val payees = (1..600).map { n ->
            SyncRecord(
                EntityType.PAYEE, id(1_000L + n), mapOf("name" to FieldValue(v("Payee $n"), t0)), createdAt = 1_000, authorId = "scenario",
            )
        }
        val operations = listOf(
            operation(op1, shape("EXPENSE", account, 100, null, null, category, t0) + mapOf("comment" to FieldValue(v("initial"), t0), "date" to FieldValue(v("2030-05-17"), t0))),
            operation(op2, shape("EXPENSE", account, 100, null, null, category, t0) + mapOf("comment" to FieldValue(v("initial"), t0), "date" to FieldValue(v("2030-05-17"), t0))),
            operation(op3, shape("EXPENSE", account, 100, null, null, category, t0) + mapOf("date" to FieldValue(v("2030-05-17"), t0))),
        )
        val initial = payees + operations
        push(owner.token, initial.take(400))
        push(owner.token, initial.drop(400))
        val replicaA = Replica()
        val replicaB = Replica()
        initial.forEach(replicaA::apply)
        pullInto(replicaA, owner.token)

        val invite = client.createInvite(owner.token)
        val second = client.joinFamily(invite.code)
        val secondNode = second.deviceId
        pullInto(replicaB, second.token)
        assertEquals(initial.size, replicaB.records.size)

        // Офлайн: A — владелец, B — второе устройство; метки B позже соответствующих меток A.
        val aEdit = base + 10_000
        val bEdit = base + 20_000
        val aOps = listOf(
            operation(op1, shape("EXPENSE", account, 100, null, null, category2(), Hlc(aEdit, 0, ownerNode)).filterKeys { it == "categoryId" }
                + shape("EXPENSE", account, 100, null, null, category, t0).filterKeys { it != "categoryId" }),
            operation(op2, mapOf("deletedAt" to FieldValue(v(aEdit), Hlc(aEdit + 1, 0, ownerNode)))),
            operation(
                op3,
                shape("INCOME", null, null, account, 100, category, t0) // вид и стороны меняются с меткой A
                    .mapValues { (name, value) ->
                        if (name in setOf("kind", "outcomeAccountId", "outcomeAmount", "incomeAccountId", "incomeAmount")) {
                            FieldValue(value.v, Hlc(aEdit + 2, 0, ownerNode))
                        } else {
                            value
                        }
                    },
            ),
            SyncRecord(
                EntityType.BUDGET_ALLOCATION, allocationKey,
                mapOf(
                    "categoryId" to FieldValue(v(category), Hlc(aEdit + 3, 0, ownerNode)),
                    "month" to FieldValue(v("2030-05"), Hlc(aEdit + 3, 0, ownerNode)),
                    "amount" to FieldValue(v(100L), Hlc(aEdit + 3, 0, ownerNode)),
                    "currency" to FieldValue(v("AMD"), Hlc(aEdit + 3, 0, ownerNode)),
                ),
                createdAt = aEdit, authorId = "scenario-a",
            ),
        )
        val bOps = listOf(
            operation(
                op1,
                shape("EXPENSE", account, 250, null, null, category, t0).filterKeys { it == "outcomeAmount" }
                    .mapValues { (_, value) -> FieldValue(value.v, Hlc(bEdit, 0, secondNode)) } +
                    shape("EXPENSE", account, 100, null, null, category, t0).filterKeys { it != "outcomeAmount" } +
                    mapOf("comment" to FieldValue(v("edited by B"), Hlc(bEdit, 1, secondNode))),
            ),
            operation(op2, mapOf("comment" to FieldValue(v("edited after deletion"), Hlc(bEdit + 1, 0, secondNode)))),
            operation(
                op3,
                shape("EXPENSE", account, 150, null, null, category, t0).mapValues { (name, value) ->
                    if (name == "outcomeAmount") FieldValue(value.v, Hlc(bEdit + 2, 0, secondNode)) else value
                },
            ),
            SyncRecord(
                EntityType.BUDGET_ALLOCATION, allocationKey,
                mapOf(
                    "categoryId" to FieldValue(v(category), Hlc(bEdit + 3, 0, secondNode)),
                    "month" to FieldValue(v("2030-05"), Hlc(bEdit + 3, 0, secondNode)),
                    "amount" to FieldValue(v(200L), Hlc(bEdit + 3, 0, secondNode)),
                    "currency" to FieldValue(v("AMD"), Hlc(bEdit + 3, 0, secondNode)),
                ),
                createdAt = bEdit, authorId = "scenario-b",
            ),
        )

        // Офлайн каждое устройство применяет свои правки у себя, потом обмен в неудобном порядке:
        // поздние правки B приходят на сервер первыми, ранние A — после; дальше инкрементальный pull.
        aOps.forEach(replicaA::apply)
        bOps.forEach(replicaB::apply)
        push(second.token, bOps)
        push(owner.token, aOps)
        pullInto(replicaA, owner.token)
        pullInto(replicaB, second.token)

        val ownerState = pullAll(owner.token).associateBy { it.id }
        assertEquals(ownerState.mapValues { it.value.fields }, replicaA.fields())
        assertEquals(ownerState.mapValues { it.value.fields }, replicaB.fields())

        fun field(recordId: String, name: String): JsonElement = ownerState.getValue(recordId).fields.getValue(name).v
        val actual = listOf(
            field(op1, "categoryId"), field(op1, "outcomeAmount"), field(op1, "comment"),
            field(op2, "deletedAt"), field(op2, "comment"),
            field(allocationKey, "amount"),
            field(op3, "kind"), field(op3, "outcomeAmount"), field(op3, "incomeAccountId"),
        )
        val expected = listOf(
            v(category2()), v(250L), v("edited by B"),
            v(aEdit), v("edited after deletion"),
            v(200L),
            v("EXPENSE"), v(150L), JsonNull,
        )
        assertEquals(expected, actual)
        assertEquals(1, ownerState.keys.count { it == allocationKey })
    }

    private fun category2() = id(12)
}
