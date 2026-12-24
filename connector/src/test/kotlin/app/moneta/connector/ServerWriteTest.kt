package app.moneta.connector

import app.moneta.connector.replica.Replicas
import app.moneta.connector.tool.ConnectorTool
import app.moneta.connector.tool.ReplayGuard
import app.moneta.connector.tool.ToolRunner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.server.connector.ServerConnectorBackend
import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.rates.RatesRepository
import app.moneta.server.sync.SyncService
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.entity.EntitySchemas
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.sql.Connection
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock

private val ARGS = arrayOf("account" to "Кошелёк", "amount" to "10", "request_id" to "request-0001")

/** Путь записи целиком: инструмент, реплика, настоящий синк сервера и Postgres. */
class ServerWriteTest {
    private val postgres = EmbeddedPostgres.builder().start()
    private val db = Db(postgres.postgresDatabase.also(Db::migrate))
    private val backend = ServerConnectorBackend(db, SyncService(db, Clock.System), RatesRepository(db))
    private val replicas = Replicas(backend, Clock.System)
    private val runner = ToolRunner(replicas, ReplayGuard(Clock.System), Clock.System)
    private val alice = principal()

    @BeforeTest
    fun setUp() = runBlocking {
        db.tx { c ->
            c.update("insert into family (id, name, created_at) values (?, ?, now())", alice.familyId, "Семья")
            c.update("insert into member (id, family_id, name, role, created_at) values (?, ?, ?, 'MEMBER', now())", alice.memberId, alice.familyId, "Участник")
            addDevice(c, alice)
        }
        replicas.use(alice) {
            it.refresh()
            it.koin.get<AccountRepository>().create(accountInput("Кошелёк", 100_000))
            it.send()
        }
    }

    private fun addDevice(c: Connection, principal: ConnectorPrincipal) {
        c.update(
            "insert into device (id, family_id, member_id, name, token_hash, created_at) values (?, ?, ?, ?, ?, now())",
            principal.deviceId, principal.familyId, principal.memberId, "Коннектор", UUID.randomUUID().toString().toByteArray(),
        )
    }

    @AfterTest
    fun tearDown() = runBlocking {
        replicas.close()
        postgres.close()
    }

    private suspend fun call(tool: ConnectorTool) =
        runner.call(alice, tool, JsonObject(ARGS.associate { it.first to JsonPrimitive(it.second) })).reply()

    /** Автор записи и устройство, приславшее изменение, для каждой операции семьи. */
    private fun operations(): List<Pair<String, UUID>> = db.tx { c ->
        c.query(
            """select r.author_id, s.device_id from sync_record r
               join sync_change s on s.family_id = r.family_id and s.record_id = r.record_id and s.entity_type = r.entity_type
               where r.family_id = ? and r.entity_type = 'OPERATION'""",
            alice.familyId,
        ) { it.getString(1) to it.getObject(2, UUID::class.java) }
    }

    @Test
    fun `WHEN a record is written EXPECT the member as author and the connector as device`() = runBlocking {
        // Prepare
        val expected = listOf<Any>(false, listOf(alice.memberId.toString() to alice.deviceId))

        // Do
        val reply = call(expenseTool())
        val actual = listOf<Any>(reply.isError, operations())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the record breaks the schema EXPECT the server to reject it`() = runBlocking {
        // Prepare
        val field = EntitySchemas.of(EntityType.OPERATION).rules.keys.first()
        val broken = SyncRecord(
            EntityType.OPERATION, UUID.randomUUID().toString(),
            mapOf(field to FieldValue(JsonObject(emptyMap()), Hlc(1, 0, "node"))),
            1, alice.memberId.toString(), null,
        )
        val expected = listOf<Any>(1, emptyList<Pair<String, UUID>>())

        // Do
        val response = backend.push(alice, listOf(broken))
        val actual = listOf<Any>(response.rejected.size, operations())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the device is revoked before the push EXPECT the revoked error and nothing saved`() = runBlocking {
        // Prepare
        val tool = expenseTool { db.tx { it.update("update device set revoked_at = now() where id = ?", alice.deviceId) } }
        val expected = listOf<Any>(
            Reply("Доступ отозван в приложении. Подключите moneta заново.", true), emptyList<Pair<String, UUID>>(),
        )

        // Do
        val reply = call(tool)
        val actual = listOf<Any>(reply, operations())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a device is revoked EXPECT the sweep to close its replica and keep the other one`() = runBlocking {
        // Prepare
        val other = ConnectorPrincipal(alice.familyId, alice.memberId, UUID.randomUUID())
        db.tx { addDevice(it, other) }
        suspend fun warm(principal: ConnectorPrincipal) = replicas.use(principal) { it.also { replica -> replica.refresh() } }
        val revoked = warm(alice)
        val alive = warm(other)
        db.tx { it.update("update device set revoked_at = now() where id = ?", alice.deviceId) }
        val expected = listOf(true, false)

        // Do
        replicas.evictRevoked()
        val actual = listOf(revoked.closed, alive.closed)

        // Check
        assertEquals(expected, actual)
    }
}
