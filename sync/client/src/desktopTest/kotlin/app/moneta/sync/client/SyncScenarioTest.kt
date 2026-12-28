package app.moneta.sync.client

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.payee.PayeeUnmerge
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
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

    private val TestClient.rules: RecurringOperationRepository get() = get()

    /** One live record of every kind that can be deleted and brought back; none is used by an operation. */
    private inner class Directory(val category: CategoryId, val tag: TagId, val payee: PayeeId, val rule: RecurringOperationId) {
        suspend fun deleteOn(client: TestClient) {
            client.categories.delete(category)
            client.tags.delete(tag)
            client.payees.delete(payee)
            client.rules.delete(rule)
        }

        suspend fun restoreOn(client: TestClient) {
            client.categories.restore(category)
            client.tags.restore(tag)
            client.payees.restore(payee)
            client.rules.restore(rule)
        }

        suspend fun renameOn(client: TestClient) {
            client.categories.update(category, CategoryInput(null, "Gifts 2", CategoryKind.EXPENSE, archived = false, color = null, icon = null))
            client.tags.update(tag, TagInput("trip 2", archived = false))
            client.payees.rename(payee, "Shop 2")
            client.rules.update(rule, client.rules.observeRecurringOperation(rule).first()!!.toInput().copy(comment = "rent 2"))
        }

        /** Names of the live ones. */
        suspend fun liveOn(client: TestClient): List<String?> = listOf(
            client.categories.observeCategory(category).first()?.name,
            client.tags.observeTags().first().firstOrNull { it.id == tag }?.name,
            client.payees.observePayees().first().firstOrNull { it.id == payee }?.name,
            client.rules.observeRecurringOperation(rule).first()?.comment,
        )
    }

    private suspend fun familyWithDirectory(): Directory {
        val (account, _) = ownerWithFamily()
        val directory = Directory(
            category = owner.category("Gifts"),
            tag = owner.tags.create(TagInput("trip", archived = false)),
            payee = owner.payees.create("Shop"),
            rule = owner.rules.create(
                RecurringOperationInput(OperationDetails.Expense(account, 9_000, null, null), "rent", RecurrenceRule(day, null, PeriodUnit.MONTH, 1)),
            ),
        )
        owner.engine.sync()
        memberJoined()
        return directory
    }

    private val gone = listOf<String?>(null, null, null, null)
    private val live = listOf<String?>("Gifts", "trip", "Shop", "rent")
    private val renamed = listOf<String?>("Gifts 2", "trip 2", "Shop 2", "rent 2")

    @Test
    fun `WHEN category, tag, payee and rule deleted and restored EXPECT each step on the other device`() = runBlocking {
        // Prepare
        val directory = familyWithDirectory()
        val expected = listOf(live, gone, live, live)

        // Do
        val before = directory.liveOn(member)
        owner.advance(1)
        directory.deleteOn(owner)
        owner.engine.sync()
        member.engine.sync()
        val deleted = directory.liveOn(member)
        owner.advance(1)
        directory.restoreOn(owner)
        owner.engine.sync()
        member.engine.sync()
        val restored = directory.liveOn(member)
        member.engine.sync()
        owner.engine.sync()
        val actual = listOf(before, deleted, restored, directory.liveOn(owner))

        // Check
        assertEquals(expected, actual)
    }

    /**
     * The next three play the phone on 1.2.1: its sync client, protocol and schema are the same as here, it only has no
     * `restore` and `unmerge`, so the member never calls them.
     */
    @Test
    fun `WHEN old phone edits offline what was deleted meanwhile EXPECT it stays deleted on both`() = runBlocking {
        // Prepare
        val directory = familyWithDirectory()
        val expected = listOf(gone, gone)

        // Do
        owner.advance(1)
        directory.deleteOn(owner)
        owner.engine.sync()
        member.advance(2)
        directory.renameOn(member)
        repeat(2) {
            member.engine.sync()
            owner.engine.sync()
        }
        val actual = listOf(directory.liveOn(member), directory.liveOn(owner))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN old phone missed the delete and the restore and edits offline EXPECT the records live with its edits`() = runBlocking {
        // Prepare
        val directory = familyWithDirectory()
        val expected = listOf(renamed, renamed)

        // Do
        owner.advance(1)
        directory.deleteOn(owner)
        owner.engine.sync()
        member.advance(2)
        directory.renameOn(member)
        owner.advance(2)
        directory.restoreOn(owner)
        owner.engine.sync()
        repeat(2) {
            member.engine.sync()
            owner.engine.sync()
        }
        val actual = listOf(directory.liveOn(member), directory.liveOn(owner))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN old phone itself deleted and another device restored EXPECT the records live after its next edits`() = runBlocking {
        // Prepare
        val directory = familyWithDirectory()
        val expected = listOf(renamed, renamed)

        // Do
        // The clock of the phone is ahead: its deletion carries a later wall time than the restore.
        member.advance(4)
        directory.deleteOn(member)
        member.engine.sync()
        owner.engine.sync()
        owner.advance(1)
        directory.restoreOn(owner)
        owner.engine.sync()
        member.engine.sync()
        directory.renameOn(member)
        member.engine.sync()
        owner.engine.sync()
        val actual = listOf(directory.liveOn(member), directory.liveOn(owner))

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun TestClient.expenseOf(id: OperationId) = operations.observeOperation(id).first()!!.details as OperationDetails.Expense

    private suspend fun TestClient.changeExpense(id: OperationId, change: (OperationDetails.Expense) -> OperationDetails.Expense) =
        edit(id) { it.input().copy(details = change(it.details as OperationDetails.Expense)) }

    private suspend fun TestClient.paid(account: AccountId, payee: PayeeId): OperationId =
        operations.create(OperationInput(day, OperationDetails.Expense(account, 1_000, null, payee), null, emptySet()))

    @Test
    fun `WHEN the other device edits between a merge and its return EXPECT its edits kept and the rest returned on both`() = runBlocking {
        // Prepare
        val (account, _) = ownerWithFamily()
        val from = owner.payees.create("Shop")
        val into = owner.payees.create("Магазин")
        val other = owner.payees.create("Other")
        val repriced = owner.paid(account, from)
        val repaid = owner.paid(account, from)
        val untouched = owner.paid(account, from)
        owner.engine.sync()
        memberJoined()
        owner.advance(1)
        val merge = owner.payees.merge(from, into)
        owner.engine.sync()
        member.engine.sync()
        val state = listOf(from to 2_500L, other to 1_000L, from to 1_000L) to setOf(from, into, other)
        val expected = PayeeUnmerge(returned = 2, skipped = 1) to listOf(state, state)

        // Do
        member.advance(2)
        member.changeExpense(repriced) { it.copy(amountMinor = 2_500) }
        member.changeExpense(repaid) { it.copy(payeeId = other) }
        member.engine.sync()
        owner.engine.sync()
        owner.advance(2)
        val result = owner.payees.unmerge(merge)
        owner.engine.sync()
        member.engine.sync()
        val actual = result to listOf(owner, member).map { client ->
            listOf(repriced, repaid, untouched).map { id -> client.expenseOf(id).let { it.payeeId to it.amountMinor } } to
                client.payees.observePayees().first().map { it.id }.toSet()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits of an old phone arrive after the merge was returned EXPECT payee returned with its amount and name`() = runBlocking {
        // Prepare
        val (account, _) = ownerWithFamily()
        val from = owner.payees.create("Shop")
        val into = owner.payees.create("Магазин")
        val operation = owner.paid(account, from)
        owner.engine.sync()
        memberJoined()
        owner.advance(1)
        val merge = owner.payees.merge(from, into)
        owner.engine.sync()
        val state = Triple(from, 2_500L, "Shop 2")
        val expected = listOf(state, state)

        // Do
        // The phone has not seen the merge.
        member.advance(2)
        member.changeExpense(operation) { it.copy(amountMinor = 2_500) }
        member.payees.rename(from, "Shop 2")
        owner.advance(2)
        owner.payees.unmerge(merge)
        owner.engine.sync()
        repeat(2) {
            member.engine.sync()
            owner.engine.sync()
        }
        val actual = listOf(owner, member).map { client ->
            val expense = client.expenseOf(operation)
            Triple(expense.payeeId, expense.amountMinor, client.payees.observePayees().first().firstOrNull { it.id == from }?.name)
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN old phone edits offline an operation of a payee merged meanwhile EXPECT the merge holds on both`() = runBlocking {
        // Prepare
        val (account, _) = ownerWithFamily()
        val from = owner.payees.create("Shop")
        val into = owner.payees.create("Магазин")
        val operation = owner.paid(account, from)
        owner.engine.sync()
        memberJoined()
        val state = Triple(into, 2_500L, setOf(into))
        val expected = listOf(state, state)

        // Do
        owner.advance(1)
        owner.payees.merge(from, into)
        owner.engine.sync()
        member.advance(2)
        member.changeExpense(operation) { it.copy(amountMinor = 2_500) }
        member.payees.rename(from, "Shop 2")
        repeat(2) {
            member.engine.sync()
            owner.engine.sync()
        }
        val actual = listOf(owner, member).map { client ->
            val expense = client.expenseOf(operation)
            Triple(expense.payeeId, expense.amountMinor, client.payees.observePayees().first().map { it.id }.toSet())
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN imported payees merged and returned EXPECT the import key follows on the other device in either id order`() = runBlocking {
        // Prepare
        ownerWithFamily()
        // Records are pushed by id: one pair hands the key over to a smaller id, the other to a bigger one.
        val pairs = listOf(true, false).map { fromIsSmaller ->
            val ref = ExternalRef(ExternalSource.ZENMONEY, "key-$fromIsSmaller")
            var from: PayeeId
            var into: PayeeId
            do {
                from = owner.payees.create("From $fromIsSmaller")
                into = owner.payees.create("Into $fromIsSmaller")
                val fits = (from.value.toString() < into.value.toString()) == fromIsSmaller
                if (!fits) {
                    owner.payees.delete(from)
                    owner.payees.delete(into)
                }
            } while (!fits)
            owner.database.payeeQueries.setExternal(ref.source.name, ref.id, owner.clock.millis, from.value.toString())
            Triple(ref, from, into)
        }
        owner.engine.sync()
        memberJoined()
        suspend fun holders() = pairs.map { (ref, _, _) -> member.payees.findByExternalRef(ref)?.id }
        suspend fun syncBoth() {
            owner.engine.sync()
            member.engine.sync()
            assertNull((member.engine.status.value as SyncStatus.Connected).problem)
        }
        val expected = listOf(pairs.map { it.second }, pairs.map { it.third }, pairs.map { it.second })

        // Do
        val before = holders()
        owner.advance(1)
        val merges = pairs.map { (_, from, into) -> owner.payees.merge(from, into) }
        syncBoth()
        val merged = holders()
        owner.advance(1)
        merges.reversed().forEach { owner.payees.unmerge(it) }
        syncBoth()
        val actual = listOf(before, merged, holders())

        // Check
        assertEquals(expected, actual)
    }

    /** An imported payee [from] and two others, one operation and one regular rule on each. */
    private class PayeeTrio(
        val ref: ExternalRef,
        val from: PayeeId,
        val second: PayeeId,
        val third: PayeeId,
        val operations: List<OperationId>,
        val rules: List<RecurringOperationId>,
    )

    /** What a device shows of a trio: the payee of every operation and rule (`null` — not shown), the key holder, live payees. */
    private data class TrioView(val operations: List<PayeeId?>, val rules: List<PayeeId?>, val keyHolder: PayeeId?, val live: Set<PayeeId>)

    private suspend fun trio(key: String, account: AccountId): PayeeTrio {
        val ref = ExternalRef(ExternalSource.ZENMONEY, key)
        val ids = listOf(owner.payees.create("From $key", ref), owner.payees.create("Second $key"), owner.payees.create("Third $key"))
        val rules = owner.get<RecurringOperationRepository>()
        return PayeeTrio(
            ref, ids[0], ids[1], ids[2], ids.map { owner.paid(account, it) },
            ids.map { rules.create(RecurringOperationInput(OperationDetails.Expense(account, 500, null, it), null, RecurrenceRule(day, null, PeriodUnit.MONTH, 1))) },
        )
    }

    private suspend fun TestClient.view(trio: PayeeTrio): TrioView {
        val operations = allOperations().associate { it.id to (it.details as OperationDetails.Expense).payeeId }
        val rules = get<RecurringOperationRepository>().observeRecurringOperations().first()
            .associate { it.id to (it.details as OperationDetails.Expense).payeeId }
        val live = payees.observePayees().first().map { it.id }.toSet()
        return TrioView(
            trio.operations.map { operations[it] }, trio.rules.map { rules[it] }, payees.findByExternalRef(trio.ref)?.id,
            live intersect setOf(trio.from, trio.second, trio.third),
        )
    }

    private fun trioView(payees: List<PayeeId>, keyHolder: PayeeId, live: Set<PayeeId>) = TrioView(payees, payees, keyHolder, live)

    /** Syncs [order] until everything is exchanged, then joins a new device; views of [trios] and the sync problem on every device. */
    private suspend fun viewsAfterSync(order: List<TestClient>, trios: List<PayeeTrio>) =
        TestClient("fresh", start).use { fresh ->
            repeat(3) { order.forEach { it.engine.sync() } }
            fresh.engine.join(server.url, owner.engine.createInvite().code, "Third", "New phone")
            repeat(2) { (order + fresh).forEach { it.engine.sync() } }
            listOf(owner, member, fresh).associate { client ->
                client.name to (trios.map { client.view(it) } to (client.engine.status.value as SyncStatus.Connected).problem)
            }
        }

    private fun onEveryDevice(vararg views: TrioView) =
        listOf("owner", "member", "fresh").associateWith { views.toList() to null }

    private suspend fun mergeIntoDifferentPayees(order: List<TestClient>) {
        // Prepare
        val account = owner.account("Card")
        val memberLater = trio("member-later", account)
        val ownerLater = trio("owner-later", account)
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        memberJoined()
        val expected = onEveryDevice(
            trioView(listOf(memberLater.third, memberLater.second, memberLater.third), memberLater.third, setOf(memberLater.second, memberLater.third)),
            trioView(listOf(ownerLater.second, ownerLater.second, ownerLater.third), ownerLater.second, setOf(ownerLater.second, ownerLater.third)),
        )

        // Do
        owner.advance(2)
        owner.payees.merge(memberLater.from, memberLater.second)
        member.advance(3)
        member.payees.merge(memberLater.from, memberLater.third)
        member.payees.merge(ownerLater.from, ownerLater.third)
        owner.advance(2)
        owner.payees.merge(ownerLater.from, ownerLater.second)
        val actual = viewsAfterSync(order, listOf(memberLater, ownerLater))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two devices merge an imported payee into different ones offline and owner syncs first EXPECT later merge on every device`() =
        runBlocking { mergeIntoDifferentPayees(listOf(owner, member)) }

    @Test
    fun `WHEN two devices merge an imported payee into different ones offline and member syncs first EXPECT later merge on every device`() =
        runBlocking { mergeIntoDifferentPayees(listOf(member, owner)) }

    private suspend fun returnAgainstMerge(order: List<TestClient>) {
        // Prepare
        val account = owner.account("Card")
        val memberLater = trio("member-later", account)
        val ownerLater = trio("owner-later", account)
        val merges = listOf(memberLater, ownerLater).map { owner.payees.merge(it.from, it.second) }
        owner.engine.createFamily(server.url, server.secret, "Family", "Owner", "Phone")
        memberJoined()
        val expected = onEveryDevice(
            trioView(listOf(memberLater.third, memberLater.third, memberLater.third), memberLater.third, setOf(memberLater.from, memberLater.third)),
            trioView(listOf(ownerLater.from, ownerLater.third, ownerLater.third), ownerLater.from, setOf(ownerLater.from, ownerLater.third)),
        )

        // Do
        owner.advance(2)
        owner.payees.unmerge(merges[0])
        member.advance(3)
        member.payees.merge(memberLater.second, memberLater.third)
        member.payees.merge(ownerLater.second, ownerLater.third)
        owner.advance(2)
        owner.payees.unmerge(merges[1])
        val actual = viewsAfterSync(order, listOf(memberLater, ownerLater))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a merge is returned while another device merges its target offline and owner syncs first EXPECT later one on every device`() =
        runBlocking { returnAgainstMerge(listOf(owner, member)) }

    @Test
    fun `WHEN a merge is returned while another device merges its target offline and member syncs first EXPECT later one on every device`() =
        runBlocking { returnAgainstMerge(listOf(member, owner)) }

    @Test
    fun `WHEN payee with a deleted operation merged and returned EXPECT the operation follows on the other device`() = runBlocking {
        // Prepare
        val (account, _) = ownerWithFamily()
        val from = owner.payees.create("Shop")
        val into = owner.payees.create("Магазин")
        val operation = owner.paid(account, from)
        owner.operations.delete(operation)
        owner.engine.sync()
        memberJoined()
        val expected = listOf(from, into, from).map { it.value.toString() to true }
        fun onMember() = member.database.syncQueries.operationById(operation.value.toString()).executeAsOne()
            .let { it.payee_id to (it.deleted_at != null) }

        // Do
        val before = onMember()
        owner.advance(1)
        val merge = owner.payees.merge(from, into)
        owner.engine.sync()
        member.engine.sync()
        val merged = onMember()
        owner.advance(1)
        owner.payees.unmerge(merge)
        owner.engine.sync()
        member.engine.sync()
        val actual = listOf(before, merged, onMember())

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
