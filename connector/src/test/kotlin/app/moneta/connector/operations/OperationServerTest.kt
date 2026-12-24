package app.moneta.connector.operations

import app.moneta.connector.accountInput
import app.moneta.connector.connectorTools
import app.moneta.connector.principal
import app.moneta.connector.replica.Replicas
import app.moneta.connector.reply
import app.moneta.connector.tool.ReplayGuard
import app.moneta.connector.tool.ToolRunner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.server.connector.ServerConnectorBackend
import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.rates.RatesRepository
import app.moneta.server.sync.SyncService
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock

private val ARGS = JsonObject(
    mapOf(
        "kind" to "expense", "account" to "Кошелёк", "amount" to "10", "payee" to "Магазин", "tags" to listOf("поездка"),
        "comment" to "Чай 🍵", "request_id" to "request-0001",
    ).mapValues { json(it.value) },
)

/** Операция с новыми получателем и метками на настоящем синке сервера и Postgres. */
class OperationServerTest {
    private val postgres = EmbeddedPostgres.builder().start()
    private val db = Db(postgres.postgresDatabase.also(Db::migrate))
    private val backend = ServerConnectorBackend(db, SyncService(db, Clock.System), RatesRepository(db))
    private val alice = principal()

    @BeforeTest
    fun setUp() = runBlocking {
        db.tx { c ->
            c.update("insert into family (id, name, created_at) values (?, ?, now())", alice.familyId, "Семья")
            c.update(
                "insert into member (id, family_id, name, role, created_at) values (?, ?, ?, 'MEMBER', now())",
                alice.memberId, alice.familyId, "Участник",
            )
            c.update(
                "insert into device (id, family_id, member_id, name, token_hash, created_at) values (?, ?, ?, ?, ?, now())",
                alice.deviceId, alice.familyId, alice.memberId, "Коннектор", UUID.randomUUID().toString().toByteArray(),
            )
        }
        val replicas = Replicas(backend, Clock.System)
        replicas.use(alice) {
            it.refresh()
            it.koin.get<AccountRepository>().create(accountInput("Кошелёк", 100_000))
            it.send()
        }
        replicas.close()
    }

    @AfterTest
    fun tearDown() = postgres.close()

    /** Каждый вызов — на новых репликах и журнале повторов, как после перезапуска сервера. */
    private suspend fun addAfterRestart(): Boolean {
        val replicas = Replicas(backend, Clock.System)
        val add = connectorTools.single { it.definition.name == "add_operation" }
        return try {
            ToolRunner(replicas, ReplayGuard(Clock.System), Clock.System).call(alice, add, ARGS).reply().isError
        } finally {
            replicas.close()
        }
    }

    private fun counts(): Map<String, Int> = db.tx { c ->
        c.query(
            "select entity_type, count(*) from sync_record where family_id = ? and entity_type in ('OPERATION', 'PAYEE', 'TAG') group by 1",
            alice.familyId,
        ) { it.getString(1) to it.getInt(2) }
    }.toMap()

    @Test
    fun `WHEN the operation is added and repeated after a restart EXPECT one operation with its payee and tags`() = runBlocking {
        // Prepare
        val expected = listOf(false, false) to mapOf("OPERATION" to 1, "PAYEE" to 1, "TAG" to 2)

        // Do
        val errors = List(2) { addAfterRestart() }
        val actual = errors to counts()

        // Check
        assertEquals(expected, actual)
    }
}
