package app.moneta.sync.client

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)

/**
 * Clients against a real server (Netty + embedded Postgres): owner upload (S6), joining from a clean slate (5a),
 * offline edits of two devices converging by field (S4), revocation.
 */
class SyncScenarioTest {
    private val server = TestServer()
    // Close to the server clock: the engine takes the server time into its HLC, edits are minutes ahead of it.
    private val start = System.currentTimeMillis()
    private val owner = TestClient("owner", start)
    private val member = TestClient("member", start)

    @AfterTest
    fun tearDown() {
        owner.close()
        member.close()
        server.close()
    }

    private suspend fun TestClient.account(name: String): AccountId =
        accounts.create(AccountInput(name, AccountType.CARD, AMD, inBudget = true, archived = false, startBalanceMinor = 0, startDate = day, loanTerms = null))

    private suspend fun TestClient.category(name: String): CategoryId =
        categories.create(CategoryInput(null, name, CategoryKind.EXPENSE, archived = false, color = null, icon = null))

    private suspend fun TestClient.expense(account: AccountId, amount: Long, category: CategoryId?, comment: String?): OperationId =
        operations.create(OperationInput(day, OperationDetails.Expense(account, amount, category, null), comment, emptySet()))

    private suspend fun TestClient.edit(id: OperationId, change: (Operation) -> OperationInput) {
        val current = operations.observeOperation(id).first()!!
        operations.update(id, change(current))
    }

    private fun Operation.input() = OperationInput(date, details, comment, tagIds)

    private suspend fun TestClient.allOperations() = operations.observeOperations(OperationFilter()).first().sortedBy { it.id.value.toString() }

    private suspend fun ownerWithFamily(): Pair<AccountId, OperationId> {
        val account = owner.account("Card")
        val food = owner.category("Food")
        val operation = owner.expense(account, 1_000, food, "lunch")
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        return account to operation
    }

    private suspend fun memberJoined() {
        val code = owner.engine.createInvite().code
        member.engine.join(server.url, code, "Member", "Tablet")
    }

    @Test
    fun `WHEN owner uploads and member joins with own data EXPECT member has exactly owner's data`() = runBlocking {
        // Prepare
        ownerWithFamily()
        val stray = member.account("Member's own")
        member.expense(stray, 5, null, "will be wiped")

        // Do
        memberJoined()

        // Check
        assertEquals(owner.allOperations().map { it.copy(meta = it.meta.copy(updatedAt = it.meta.createdAt)) },
            member.allOperations().map { it.copy(meta = it.meta.copy(updatedAt = it.meta.createdAt)) })
        assertEquals(owner.accounts.observeAccounts().first().map { it.name }, member.accounts.observeAccounts().first().map { it.name })
    }

    @Test
    fun `WHEN owner uploads EXPECT records authored by the owner member`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()

        // Do
        memberJoined()

        // Check
        val ownerMember = owner.engine.family.value!!.members.single { it.name == "Owner" }.id
        assertEquals(ownerMember, member.operations.observeOperation(operation).first()!!.meta.authorId.value.toString())
    }

    @Test
    fun `WHEN two devices edit different fields offline EXPECT both edits kept on both`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()
        memberJoined()
        val drinks = owner.category("Drinks")
        owner.engine.sync()
        member.engine.sync()

        // Do
        owner.advance(1)
        owner.edit(operation) { it.input().copy(comment = "dinner") }
        member.advance(2)
        member.edit(operation) {
            val details = it.details as OperationDetails.Expense
            it.input().copy(details = details.copy(amountMinor = 2_500, categoryId = drinks))
        }
        owner.engine.sync()
        member.engine.sync()
        owner.engine.sync()

        // Check
        val expected = listOf("dinner" to 2_500L, "dinner" to 2_500L)
        val actual = listOf(owner, member).map { c ->
            c.operations.observeOperation(operation).first()!!.let { it.comment to (it.details as OperationDetails.Expense).amountMinor }
        }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two devices edit one field offline EXPECT later edit wins regardless of sync order`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()
        memberJoined()

        // Do
        member.advance(1)
        member.edit(operation) { it.input().copy(comment = "earlier") }
        owner.advance(2)
        owner.edit(operation) { it.input().copy(comment = "later") }
        owner.engine.sync()
        member.engine.sync()
        owner.engine.sync()

        // Check
        val expected = listOf("later", "later")
        val actual = listOf(owner, member).map { it.operations.observeOperation(operation).first()!!.comment }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one device deletes and the other edits later EXPECT operation deleted on both`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()
        memberJoined()

        // Do
        owner.advance(1)
        owner.operations.delete(operation)
        member.advance(2)
        member.edit(operation) { it.input().copy(comment = "edited after delete") }
        member.engine.sync()
        owner.engine.sync()
        member.engine.sync()

        // Check
        assertNull(owner.operations.observeOperation(operation).first())
        assertNull(member.operations.observeOperation(operation).first())
    }

    @Test
    fun `WHEN owner marks operation reconciled EXPECT member sees it reconciled`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()
        memberJoined()
        owner.advance(1)
        owner.operations.markReconciled(setOf(operation))

        // Do
        owner.engine.sync()
        member.engine.sync()
        val actual = member.operations.observeOperation(operation).first()?.reconciled

        // Check
        val expected = true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation restored after delete EXPECT alive on the other device`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()
        memberJoined()
        owner.advance(1)
        owner.operations.delete(operation)
        owner.engine.sync()
        member.engine.sync()

        // Do
        owner.advance(1)
        owner.operations.restore(operation)
        owner.engine.sync()
        member.engine.sync()

        // Check
        assertEquals("lunch", member.operations.observeOperation(operation).first()?.comment)
    }

    @Test
    fun `WHEN member creates records offline EXPECT owner receives them`() = runBlocking {
        // Prepare
        ownerWithFamily()
        memberJoined()

        // Do
        member.advance(1)
        val cash = member.account("Cash")
        val gifts = member.category("Gifts")
        val created = member.expense(cash, 700, gifts, "flowers")
        member.engine.sync()
        owner.engine.sync()

        // Check
        val received = owner.operations.observeOperation(created).first()
        assertEquals(Triple("flowers", 700L, gifts), Triple(received?.comment, (received?.details as? OperationDetails.Expense)?.amountMinor, (received?.details as? OperationDetails.Expense)?.categoryId))
    }

    @Test
    fun `WHEN owner revokes member device EXPECT member sees revoked and keeps data`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()
        memberJoined()
        val memberDevice = (member.engine.status.value as SyncStatus.Connected).deviceId

        // Do
        owner.engine.revokeDevice(memberDevice)
        member.engine.sync()

        // Check
        assertIs<SyncStatus.Revoked>(member.engine.status.value)
        assertTrue(member.operations.observeOperation(operation).first() != null)
        assertNull(member.tokens.read())
    }

    @Test
    fun `WHEN owner creates a person with a given debt and a return EXPECT member sees person, both operations and the category`() = runBlocking {
        // Prepare
        val (account, _) = ownerWithFamily()
        memberJoined()
        val envelope = owner.category("Loans")
        owner.advance(1)
        val person = owner.payees.create("Aram")
        val given = owner.operations.create(
            OperationInput(day, OperationDetails.Debt(account, 80_000, DebtDirection.GIVEN, person, envelope), null, emptySet()),
        )
        val returned = owner.operations.create(
            OperationInput(day, OperationDetails.Debt(account, 30_000, DebtDirection.RECEIVED, person), null, emptySet()),
        )
        val expected = Triple(
            "Aram",
            OperationDetails.Debt(account, 80_000, DebtDirection.GIVEN, person, envelope),
            OperationDetails.Debt(account, 30_000, DebtDirection.RECEIVED, person),
        )

        // Do
        owner.engine.sync()
        member.engine.sync()

        // Check
        val actual = Triple(
            member.payees.observePayees().first().single { it.id == person }.name,
            member.operations.observeOperation(given).first()?.details,
            member.operations.observeOperation(returned).first()?.details,
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN member renames a person EXPECT owner sees the new name`() = runBlocking {
        // Prepare
        ownerWithFamily()
        val person = owner.payees.create("Aram")
        owner.engine.sync()
        memberJoined()

        // Do
        member.advance(1)
        member.payees.rename(person, "Aram G.")
        member.engine.sync()
        owner.engine.sync()

        // Check
        val expected = "Aram G."
        val actual = owner.payees.observePayees().first().single { it.id == person }.name
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN everything synced EXPECT nothing pending on both devices`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()
        memberJoined()

        // Do
        member.advance(1)
        member.edit(operation) { it.input().copy(comment = "x") }
        member.engine.sync()
        owner.engine.sync()
        member.engine.sync()

        // Check
        val expected = listOf(0L, 0L)
        val actual = listOf(owner, member).map { (it.engine.status.value as SyncStatus.Connected).pending }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN member syncs after owner edit EXPECT one record received and none on repeat`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()
        memberJoined()
        owner.engine.sync()
        member.engine.sync()
        owner.advance(1)
        owner.edit(operation) { it.input().copy(comment = "dinner") }
        owner.engine.sync()
        val expected = listOf(1, 0)

        // Do
        val actual = listOf(member.engine.syncOnce().received, member.engine.syncOnce().received)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN owner pushes own edit EXPECT echo is not counted as received`() = runBlocking {
        // Prepare
        val (_, operation) = ownerWithFamily()
        memberJoined()
        owner.engine.sync()
        owner.advance(1)
        owner.edit(operation) { it.input().copy(comment = "dinner") }
        val expected = 0

        // Do
        val actual = owner.engine.syncOnce().received

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skipped record becomes applicable on a later sync EXPECT skipped problem stays until then and goes away`() = runBlocking {
        // Prepare
        ownerWithFamily()
        memberJoined()
        owner.engine.sync()
        member.engine.sync()
        val account = owner.account("New account")
        val operation = owner.expense(account, 5, null, "needs the account")
        owner.engine.capture()
        val ownerStore = SyncStore(owner.database.syncQueries)
        val memberStore = SyncStore(member.database.syncQueries)
        fun record(type: EntityType, id: String, revision: Long) =
            SyncRecord(type, id, ownerStore.outbox(type, id)!!.fields, revision = revision)
        val accountRecord = record(EntityType.ACCOUNT, account.value.toString(), 1_000_000_002)
        val operationRecord = record(EntityType.OPERATION, operation.value.toString(), 1_000_000_001)
        fun problem() = (member.engine.status.value as SyncStatus.Connected).problem?.let { it::class.simpleName }
        val expected = listOf("Skipped", "Skipped", null)

        // Do
        member.database.transaction { memberStore.addInbox(listOf(operationRecord)) }
        member.engine.syncOnce()
        val whileMissing = problem()
        member.engine.syncOnce()
        val stillMissing = problem()
        member.database.transaction { memberStore.addInbox(listOf(accountRecord)) }
        member.engine.syncOnce()
        val actual = listOf(whileMissing, stillMissing, problem())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two devices turn the same future operation into a one-time rule offline EXPECT one rule and no operation on both`() = runBlocking {
        // Prepare
        val (account, _) = ownerWithFamily()
        val input = OperationInput(LocalDate(2026, 12, 20), OperationDetails.Income(account, 300_000, null, null), "salary", emptySet())
        val future = owner.operations.create(input)
        memberJoined()
        owner.engine.sync()
        member.engine.sync()
        val expected = listOf(
            listOf(RecurringOperationId(future.value) to OneTimePlan.input(input)) to null,
            listOf(RecurringOperationId(future.value) to OneTimePlan.input(input)) to null,
        )

        // Do
        owner.advance(1)
        owner.get<RecurringOperationRepository>().plan(future, input)
        member.advance(2)
        member.get<RecurringOperationRepository>().plan(future, input)
        owner.engine.sync()
        member.engine.sync()
        owner.engine.sync()
        val actual = listOf(owner, member).map { c ->
            c.get<RecurringOperationRepository>().observeRecurringOperations().first().map { it.id to it.toInput() } to
                c.operations.observeOperation(future).first()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a payment posted twice and its first operation restored EXPECT neither device awaits it`() = runBlocking {
        // Prepare
        val (account, _) = ownerWithFamily()
        memberJoined()
        val input = OperationInput(day, OperationDetails.Expense(account, 700, null, null), null, emptySet())
        val ownerRules = owner.get<RecurringOperationRepository>()
        val rule = ownerRules.create(OneTimePlan.input(input))
        val first = ownerRules.post(rule, day, input)
        owner.advance(1)
        owner.operations.delete(first)
        owner.advance(1)
        val second = ownerRules.post(rule, day, input)
        owner.advance(1)
        owner.operations.delete(second)
        owner.advance(1)
        owner.engine.sync()
        member.engine.sync()
        val expected = listOf(setOf(day), setOf(day))

        // Do
        owner.operations.restore(first)
        owner.engine.sync()
        member.engine.sync()
        val actual = listOf(owner, member).map { client ->
            client.get<RecurringOperationRepository>().observeHandled().first().map { it.date }.toSet()
        }

        // Check
        assertEquals(expected, actual)
    }
}
