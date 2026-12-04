package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.engine.FieldRevisions
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.protocol.api.PushRequest
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)
private val card = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null)
private const val OPERATIONS = 1_200

/** A family whose server records were written by 0.2.x (no `reconciled`, no account planning fields) gets the 0.3.0 client. */
class LegacyFamilyUpgradeTest {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private var legacyPush = true
    private val pushedOperations = mutableListOf<Int>()
    private val owner = TestClient("owner", start) { api ->
        object : SyncApi by api {
            override suspend fun push(server: String, token: String, request: PushRequest): PushResponse {
                val records = if (legacyPush) {
                    request.records.map { record ->
                        when (record.type) {
                            EntityType.OPERATION -> record.copy(fields = record.fields - "reconciled")
                            EntityType.ACCOUNT -> record.copy(fields = record.fields - setOf("goalAmount", "goalDate", "loanAmount", "loanPaymentKind", "loanPayment"))
                            else -> record
                        }
                    }
                } else {
                    request.records
                }
                pushedOperations += records.count { it.type == EntityType.OPERATION }
                return api.push(server, token, PushRequest(records))
            }
        }
    }

    @AfterTest
    fun tearDown() {
        owner.close()
        server.close()
    }

    @Test
    fun `WHEN device of a family synced by the old client updates and re-pulls EXPECT no operations pushed back`() = runBlocking {
        // Prepare
        val account = owner.accounts.create(card)
        owner.operations.createAll(
            List(OPERATIONS) { NewOperation(OperationInput(day, OperationDetails.Expense(account, 100L + it, null, null), null, emptySet()), null, null, null) },
        )
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        legacyPush = false
        owner.get<SqlDriver>().execute(null, "UPDATE account SET goal_amount = NULL, goal_date = NULL", 0)
        owner.database.transaction {
            val local = SyncLocal(owner.database.syncQueries)
            local.set(SyncLocal.FIELDS_REVISION, null)
            local.pullScope = local.pullScope!!.removeSuffix(":f${FieldRevisions.CURRENT}")
        }
        pushedOperations.clear()
        val expected = true to 0

        // Do
        val synced = owner.engine.sync()
        val actual = synced to pushedOperations.sum()

        // Check
        assertEquals(expected, actual)
    }
}
