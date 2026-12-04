package app.moneta.sync.client

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.sync.client.api.SyncApi
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.client.engine.FieldRevisions
import app.moneta.sync.client.store.SyncLocal
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.merge.EntityType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)
private val firstGoal = AccountGoal(1_000_000, LocalDate(2027, 6, 1))
private val secondGoal = AccountGoal(2_000_000, null)
private val card = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null)

/** A device updated from a client without the account goal fields must not wipe them before it re-pulls everything. */
class FieldRevisionScenarioTest {
    private val server = TestServer()
    private val start = System.currentTimeMillis()
    private val owner = TestClient("owner", start)
    private var strippedAccountFields: Set<String> = emptySet()
    private var strippedOperationFields: Set<String> = emptySet()
    private var strippedPayeeFields: Set<String> = emptySet()
    private var failPullOnCall: Int? = null
    private var pullPageSize: Int? = null
    private var pullCalls = 0
    private val member = TestClient("member", start) { api ->
        object : SyncApi by api {
            override suspend fun pull(server: String, token: String, after: Long, limit: Int): PullResponse {
                pullCalls++
                if (pullCalls == failPullOnCall) throw SyncNetworkException(RuntimeException("connection cut"))
                val page = api.pull(server, token, after, pullPageSize ?: limit)
                return page.copy(
                    records = page.records.map { record ->
                        when (record.type) {
                            EntityType.ACCOUNT -> record.copy(fields = record.fields - strippedAccountFields)
                            EntityType.OPERATION -> record.copy(fields = record.fields - strippedOperationFields)
                            EntityType.PAYEE -> record.copy(fields = record.fields - strippedPayeeFields)
                            else -> record
                        }
                    },
                )
            }
        }
    }

    @AfterTest
    fun tearDown() {
        owner.close()
        member.close()
        server.close()
    }

    private fun TestClient.local() = SyncLocal(database.syncQueries)

    private fun TestClient.appliedRevision(): Int = database.transactionWithResult { local().appliedFieldsRevision }

    private suspend fun TestClient.goal(id: AccountId): AccountGoal? = accounts.observeAccount(id).first()?.goal

    /** The member as it was before the update: new columns empty, no applied revision, the scope without it. */
    private fun TestClient.becomeOldClient() {
        get<SqlDriver>().execute(null, "UPDATE account SET goal_amount = NULL, goal_date = NULL", 0)
        database.transaction {
            val local = local()
            local.set(SyncLocal.FIELDS_REVISION, null)
            local.pullScope = local.pullScope!!.removeSuffix(":f${FieldRevisions.CURRENT}")
        }
    }

    /** The member as it was before the update, for the operation flag: the column is empty and no revision is applied. */
    private fun TestClient.becomeOldClientWithoutReconciled() {
        get<SqlDriver>().execute(null, "UPDATE operation SET reconciled = 0", 0)
        database.transaction {
            val local = local()
            local.set(SyncLocal.FIELDS_REVISION, null)
            local.pullScope = local.pullScope!!.removeSuffix(":f${FieldRevisions.CURRENT}")
        }
    }

    private suspend fun TestClient.reconciled(id: OperationId): Boolean? = operations.observeOperation(id).first()?.reconciled

    private suspend fun TestClient.comment(id: OperationId): String? = operations.observeOperation(id).first()?.comment

    private suspend fun familyWithReconciledOperation(): OperationId {
        val account = owner.accounts.create(card)
        val operation = owner.operations.create(OperationInput(day, OperationDetails.Expense(account, 1_000, null, null), "lunch", emptySet()))
        owner.operations.markReconciled(setOf(operation))
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        return operation
    }

    private suspend fun familyWithGoal(): AccountId {
        val id = owner.accounts.create(card)
        owner.accounts.updatePlanning(id, firstGoal, null)
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        return id
    }

    @Test
    fun `WHEN updated device edits the account before re-pull EXPECT goal kept on both devices`() = runBlocking {
        // Prepare
        val id = familyWithGoal()
        member.becomeOldClient()
        member.advance(1)
        member.accounts.update(id, card.copy(name = "Renamed"))
        val expected = Triple(firstGoal, firstGoal, "Renamed")

        // Do
        member.engine.sync()
        owner.engine.sync()
        val actual = Triple(owner.goal(id), member.goal(id), owner.accounts.observeAccount(id).first()?.name)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN updated device re-pulls EXPECT current fields revision applied`() = runBlocking {
        // Prepare
        familyWithGoal()
        member.becomeOldClient()
        val expected = Pair(0, FieldRevisions.CURRENT)

        // Do
        val before = member.appliedRevision()
        member.engine.sync()
        val actual = Pair(before, member.appliedRevision())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN updated device edits the goal after re-pull EXPECT the other device gets it`() = runBlocking {
        // Prepare
        val id = familyWithGoal()
        member.becomeOldClient()
        member.engine.sync()
        member.advance(1)
        member.accounts.updatePlanning(id, secondGoal, null)
        val expected = secondGoal

        // Do
        member.engine.sync()
        owner.engine.sync()
        val actual = owner.goal(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN device is not in a family EXPECT current fields revision`() = runBlocking {
        // Prepare
        val expected = FieldRevisions.CURRENT

        // Do
        val actual = owner.appliedRevision()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family is created EXPECT current fields revision and goal edit reaches the family`() = runBlocking {
        // Prepare
        val id = owner.accounts.create(card)
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        owner.accounts.updatePlanning(id, firstGoal, null)
        val expected = Pair(FieldRevisions.CURRENT, firstGoal)

        // Do
        owner.engine.sync()
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        val actual = Pair(owner.appliedRevision(), member.goal(id))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN device joins a family EXPECT current fields revision`() = runBlocking {
        // Prepare
        familyWithGoal()
        val expected = FieldRevisions.CURRENT

        // Do
        val actual = member.appliedRevision()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN goal is set before re-pull on an account the server has no goal keys for EXPECT the goal reaches the family`() = runBlocking {
        // Prepare
        val id = owner.accounts.create(card)
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        member.becomeOldClient()
        strippedAccountFields = setOf("goalAmount", "goalDate")
        member.advance(1)
        member.accounts.updatePlanning(id, firstGoal, null)
        val expected = firstGoal

        // Do
        member.engine.sync()
        owner.engine.sync()
        val actual = owner.goal(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is reconciled before re-pull on an operation the server has no reconciled key for EXPECT it reaches the family`() = runBlocking {
        // Prepare
        val account = owner.accounts.create(card)
        val id = owner.operations.create(OperationInput(day, OperationDetails.Expense(account, 1_000, null, null), "lunch", emptySet()))
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        member.becomeOldClientWithoutReconciled()
        strippedOperationFields = setOf("reconciled")
        member.advance(1)
        member.operations.markReconciled(setOf(id))
        val expected = true

        // Do
        member.engine.sync()
        owner.engine.sync()
        val actual = owner.reconciled(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN re-pull skips an account record EXPECT fields revision not raised`() = runBlocking {
        // Prepare
        owner.accounts.create(card)
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        member.becomeOldClient()
        owner.accounts.create(card.copy(name = "Second"))
        owner.engine.sync()
        strippedAccountFields = setOf("name")
        val expected = 0

        // Do
        member.engine.sync()
        val actual = member.appliedRevision()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN re-pull is cut in the middle and resumed EXPECT whole data pulled and current revision applied`() = runBlocking {
        // Prepare
        val id = familyWithGoal()
        owner.accounts.create(card.copy(name = "Second"))
        owner.accounts.create(card.copy(name = "Third"))
        owner.engine.sync()
        member.becomeOldClient()
        pullPageSize = 1
        pullCalls = 0
        failPullOnCall = 2
        val expected = Triple(0, FieldRevisions.CURRENT, firstGoal)

        // Do
        member.engine.sync()
        val cut = member.appliedRevision()
        failPullOnCall = null
        member.engine.sync()
        val actual = Triple(cut, member.appliedRevision(), member.goal(id))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN re-pull skips a record of a type without registered fields EXPECT fields revision raised`() = runBlocking {
        // Prepare
        owner.accounts.create(card)
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        member.engine.join(server.url, owner.engine.createInvite().code, "Member", "Tablet")
        member.becomeOldClient()
        owner.payees.create("Shop")
        owner.engine.sync()
        strippedPayeeFields = setOf("name")
        val expected = FieldRevisions.CURRENT

        // Do
        member.engine.sync()
        val actual = member.appliedRevision()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN updated device edits the operation before re-pull EXPECT reconciled kept on both devices and edit delivered`() = runBlocking {
        // Prepare
        val id = familyWithReconciledOperation()
        member.becomeOldClientWithoutReconciled()
        member.advance(1)
        val current = member.operations.observeOperation(id).first()!!
        member.operations.update(id, OperationInput(current.date, current.details, "dinner", current.tagIds))
        val expected = Triple(true to true, "dinner", "dinner")

        // Do
        member.engine.sync()
        owner.engine.sync()
        val actual = Triple(owner.reconciled(id) to member.reconciled(id), owner.comment(id), member.comment(id))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN updated device re-pulls and then edits the operation EXPECT reconciled kept on both devices`() = runBlocking {
        // Prepare
        val id = familyWithReconciledOperation()
        member.becomeOldClientWithoutReconciled()
        member.engine.sync()
        member.advance(1)
        val current = member.operations.observeOperation(id).first()!!
        member.operations.update(id, OperationInput(current.date, current.details, "dinner", current.tagIds))
        val expected = true to true

        // Do
        member.engine.sync()
        owner.engine.sync()
        val actual = owner.reconciled(id) to member.reconciled(id)

        // Check
        assertEquals(expected, actual)
    }
}
