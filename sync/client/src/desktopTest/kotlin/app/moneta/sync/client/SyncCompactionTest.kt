package app.moneta.sync.client

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.sync.client.engine.SyncEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)
private const val OPERATIONS = 300

/** Database compaction after big loads and the cleanup of processed `change_log` rows, on a real server. */
class SyncCompactionTest {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val clients = mutableListOf<TestClient>()

    @AfterTest
    fun tearDown() {
        clients.forEach(TestClient::close)
        server.close()
    }

    private fun client(name: String, vacuumMinFreeBytes: Long = SyncEngine.DEFAULT_VACUUM_MIN_FREE_BYTES) =
        TestClient(name, start, vacuumMinFreeBytes = vacuumMinFreeBytes).also { clients += it }

    private suspend fun TestClient.fill(): Pair<AccountId, OperationId> {
        val account = accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null))
        val operations = (1..OPERATIONS).map { n ->
            operations.create(OperationInput(day, OperationDetails.Expense(account, n * 10L, null, null), "operation number $n", emptySet()))
        }
        return account to operations.first()
    }

    private fun TestClient.freePages(): Long = get<SqlDriver>().executeQuery(
        null,
        "PRAGMA freelist_count",
        { cursor ->
            cursor.next()
            QueryResult.Value(cursor.getLong(0) ?: 0L)
        },
        0,
    ).value

    private fun TestClient.changeLog() = database.changeLogQueries.selectAll().executeAsList()

    @Test
    fun `WHEN the first upload leaves many free pages EXPECT the database vacuumed`() = runBlocking {
        // Prepare
        val owner = client("owner", vacuumMinFreeBytes = 0)
        owner.fill()

        // Do
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        val actual = owner.freePages()

        // Check
        assertEquals(0L, actual)
    }

    @Test
    fun `WHEN free pages are below the threshold EXPECT the database not vacuumed`() = runBlocking {
        // Prepare
        val owner = client("owner")
        owner.fill()

        // Do
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        val actual = owner.freePages() > 0

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN the family is created EXPECT the change log empty`() = runBlocking {
        // Prepare
        val owner = client("owner")
        owner.fill()

        // Do
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        val actual = owner.changeLog()

        // Check
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN an edit is made after capture EXPECT it captured and pushed`() = runBlocking {
        // Prepare
        val owner = client("owner")
        val (account, operation) = owner.fill()
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        val member = client("member")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        owner.engine.sync()
        owner.advance(1)
        val current = owner.operations.observeOperation(operation).first()!!
        owner.operations.update(operation, OperationInput(current.date, OperationDetails.Expense(account, 7, null, null), "edited", current.tagIds))

        // Do
        owner.engine.sync()
        member.engine.sync()

        // Check
        assertEquals(owner.syncedState(), member.syncedState())
    }
}
