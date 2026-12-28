package app.moneta.core.database

import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlPayeeRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.database.repository.SqlSavingsGoalRepository
import app.moneta.core.database.repository.SqlTagRepository
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.properties.Delegates
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val DELETED_AT = 1_700_000_000_000
private val AMD = CurrencyCode("AMD")
private val day = LocalDate(2026, 12, 1)
private val cardInput = AccountInput("Card", AccountType.CARD, AMD, true, false, 100_000, day, null)
private val cashInput = AccountInput("Cash", AccountType.CASH, AMD, true, false, 50_000, day, null)
private val emptyInput = cashInput.copy(name = "Empty", startBalanceMinor = 0)
private val depositInput = AccountInput("Deposit", AccountType.DEPOSIT, AMD, false, false, 50_000, day, null)
private val tripRef = ExternalRef(ExternalSource.ZENMONEY, "tag-1")

/** An account or a tag deleted by another device, which did not know of its operations. */
class DeletedAccountInUseTest {
    private var time = DELETED_AT + 1_000
    private val driver = newTestDriver()
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = Instant.fromEpochMilliseconds(time++)
    }
    private val writer = RecordWriter(database, clock, { AuthorId(Uuid.NIL) }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, Uuid::random, dispatcher)
    private val operations = SqlOperationRepository(database, writer, Uuid::random, dispatcher)
    private val rules = SqlRecurringOperationRepository(database, writer, Uuid::random, dispatcher)
    private val goals = SqlSavingsGoalRepository(database, writer, Uuid::random, dispatcher)
    private val payees = SqlPayeeRepository(database, writer, Uuid::random, dispatcher)
    private val tags = SqlTagRepository(database, writer, Uuid::random, dispatcher)
    private var card: AccountId by Delegates.notNull()
    private var cash: AccountId by Delegates.notNull()

    @BeforeTest
    fun setUp() = runTest(dispatcher) {
        card = accounts.create(cardInput)
        cash = accounts.create(cashInput)
    }

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    /** As a sync does: past the check of the repository. */
    private fun deletedElsewhere(id: AccountId) = database.accountQueries.softDelete(DELETED_AT, DELETED_AT, id.value.toString())

    private fun deletedAt(id: AccountId): Long? = database.accountQueries.selectByIdIncludingDeleted(id.value.toString()).executeAsOne().deleted_at

    private fun accountLog(id: AccountId): List<String> = database.changeLogQueries.selectAll().executeAsList()
        .filter { it.entity_id == id.value.toString() }.map { it.change_type }

    private suspend fun balances(): Map<String, Long> {
        val names = accounts.observeAccounts().first().associate { it.id to it.name }
        return accounts.observeBalances(asOf = null).first().associate { names.getValue(it.accountId) to it.balance.amountMinor }
    }

    private suspend fun write(details: OperationDetails): OperationId = operations.create(input(details))

    private fun input(details: OperationDetails) = OperationInput(day, details, null, emptySet())

    private fun expense(account: AccountId, amount: Long = 1_500) = OperationDetails.Expense(account, amount, null, null)

    private fun monthly(details: OperationDetails) =
        RecurringOperationInput(details, null, RecurrenceRule(day, null, PeriodUnit.MONTH, 1, monthDay = 1))

    private fun shownWith(cashBalance: Long, cardBalance: Long = 100_000, prepare: suspend () -> Unit) = runTest(dispatcher) {
        // Prepare
        prepare()
        val expected = Triple(mapOf("Card" to cardBalance, "Cash" to cashBalance), "Cash", null)

        // Do
        deletedElsewhere(cash)
        val shown = accounts.observeAccount(cash).first()
        val actual = Triple(balances(), shown?.name, shown?.meta?.deletedAt)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted account has an expense EXPECT it alive with its start balance`() = shownWith(48_500) { write(expense(cash)) }

    @Test
    fun `WHEN deleted account has an income EXPECT it alive`() =
        shownWith(51_500) { write(OperationDetails.Income(cash, 1_500, null, null)) }

    @Test
    fun `WHEN deleted account has a debt EXPECT it alive`() =
        shownWith(41_000) { write(OperationDetails.Debt(cash, 9_000, DebtDirection.GIVEN, payees.create("Арам"))) }

    @Test
    fun `WHEN deleted account got a transfer EXPECT it alive`() =
        shownWith(53_000, 97_000) { write(OperationDetails.Transfer(card, 3_000, cash, 3_000, null)) }

    @Test
    fun `WHEN deleted account sent a transfer EXPECT it alive`() =
        shownWith(47_000, 103_000) { write(OperationDetails.Transfer(cash, 3_000, card, 3_000, null)) }

    @Test
    fun `WHEN deleted account has a rule EXPECT it alive`() = shownWith(50_000) { rules.create(monthly(expense(cash))) }

    @Test
    fun `WHEN deleted account gets a transfer by a rule EXPECT it alive`() =
        shownWith(50_000) { rules.create(monthly(OperationDetails.Transfer(card, 3_000, cash, 3_000, null))) }

    @Test
    fun `WHEN deleted account has only a goal and a deleted operation EXPECT it gone`() = runTest(dispatcher) {
        // Prepare
        val deposit = accounts.create(depositInput)
        goals.create(deposit, SavingsGoalInput("Car", 90_000, null))
        operations.delete(write(expense(deposit)))
        val expected = mapOf("Card" to 100_000L, "Cash" to 50_000L) to null

        // Do
        accounts.delete(deposit)
        val actual = balances() to accounts.observeAccount(deposit).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted account in use is deleted EXPECT Conflict`() = runTest(dispatcher) {
        // Prepare
        write(expense(cash))
        deletedElsewhere(cash)

        // Do / Check
        assertFailsWith<DomainException.Conflict> { accounts.delete(cash) }
    }

    @Test
    fun `WHEN operation of a deleted account edited EXPECT written`() = runTest(dispatcher) {
        // Prepare
        val id = write(expense(cash))
        deletedElsewhere(cash)
        val expected = mapOf("Card" to 100_000L, "Cash" to 47_000L)

        // Do
        operations.update(id, input(expense(cash, 3_000)))
        val actual = balances()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation created on a deleted account without operations EXPECT AccountGone`() = runTest(dispatcher) {
        // Prepare
        accounts.delete(cash)

        // Do / Check
        assertFailsWith<DomainException.AccountGone> { write(expense(cash)) }
    }

    @Test
    fun `WHEN operation moved to a deleted account without operations EXPECT AccountGone`() = runTest(dispatcher) {
        // Prepare
        val id = write(expense(card))
        accounts.delete(cash)

        // Do / Check
        assertFailsWith<DomainException.AccountGone> { operations.change(setOf(id)) { input(expense(cash)) } }
    }

    /** The last record of a deleted account goes: its start balance must stay. */
    private fun keptAfter(cardBalance: Long, prepare: suspend () -> suspend () -> Unit) = runTest(dispatcher) {
        // Prepare
        val leave = prepare()
        deletedElsewhere(cash)
        val expected = Triple(mapOf("Card" to cardBalance, "Cash" to 50_000L), null, listOf("CREATE", "UPDATE"))

        // Do
        leave()
        val actual = Triple(balances(), deletedAt(cash), accountLog(cash))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last operation deleted EXPECT account live for good`() =
        keptAfter(100_000) { write(expense(cash)).let { id -> { operations.delete(id) } } }

    @Test
    fun `WHEN the last operations deleted together EXPECT account live for good`() = keptAfter(100_000) {
        val ids = setOf(write(expense(cash)), write(expense(cash)))
        suspend { operations.deleteAll(ids) }
    }

    @Test
    fun `WHEN the last operations moved to another account together EXPECT account live for good`() = keptAfter(97_000) {
        val ids = setOf(write(expense(cash)), write(expense(cash)))
        suspend { operations.change(ids) { input(expense(card)) } }
    }

    @Test
    fun `WHEN the last operation changed to another account EXPECT account live for good`() =
        keptAfter(98_500) { write(expense(cash)).let { id -> { operations.update(id, input(expense(card))) } } }

    @Test
    fun `WHEN the last operation planned on another account EXPECT account live for good`() =
        keptAfter(100_000) { write(expense(cash)).let { id -> { rules.plan(id, OperationInput(LocalDate(2027, 1, 5), expense(card), null, emptySet())) } } }

    @Test
    fun `WHEN the last rule deleted EXPECT account live for good`() =
        keptAfter(100_000) { rules.create(monthly(expense(cash))).let { id -> { rules.delete(id) } } }

    @Test
    fun `WHEN the last rule moved to another account EXPECT account live for good`() =
        keptAfter(100_000) { rules.create(monthly(expense(cash))).let { id -> { rules.update(id, monthly(expense(card))) } } }

    @Test
    fun `WHEN one of two operations deleted EXPECT account still deleted and nothing written to it`() = runTest(dispatcher) {
        // Prepare
        val id = write(expense(cash))
        write(expense(cash))
        deletedElsewhere(cash)
        val expected = Triple(mapOf("Card" to 100_000L, "Cash" to 48_500L), DELETED_AT, listOf("CREATE"))

        // Do
        operations.delete(id)
        val actual = Triple(balances(), deletedAt(cash), accountLog(cash))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last operation of a deleted account with no start balance deleted EXPECT account gone and nothing written to it`() = runTest(dispatcher) {
        // Prepare
        val empty = accounts.create(emptyInput)
        val id = write(expense(empty))
        deletedElsewhere(empty)
        val expected = Triple(setOf("Card", "Cash"), DELETED_AT, listOf("CREATE"))

        // Do
        operations.delete(id)
        val actual = Triple(balances().keys, deletedAt(empty), accountLog(empty))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last operation of a live account deleted EXPECT nothing written to the account`() = runTest(dispatcher) {
        // Prepare
        val id = write(expense(cash))
        val expected = listOf("CREATE")

        // Do
        operations.delete(id)
        val actual = accountLog(cash)

        // Check
        assertEquals(expected, actual)
    }

    /** What took the last record away is taken back: the account is deleted as it was. */
    private fun deletedAgain(cashBalance: Long, prepare: suspend () -> suspend () -> Unit) = runTest(dispatcher) {
        // Prepare
        val leaveAndReturn = prepare()
        deletedElsewhere(cash)
        val expected = Triple(mapOf("Card" to 100_000L, "Cash" to cashBalance), DELETED_AT, listOf("CREATE", "UPDATE", "DELETE"))

        // Do
        leaveAndReturn()
        val actual = Triple(balances(), deletedAt(cash), accountLog(cash))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted last operation restored EXPECT account deleted as before`() = deletedAgain(48_500) {
        val id = write(expense(cash))
        suspend {
            operations.delete(id)
            operations.restore(id)
        }
    }

    @Test
    fun `WHEN last operations deleted together restored EXPECT account deleted as before`() = deletedAgain(47_000) {
        val ids = setOf(write(expense(cash)), write(expense(cash)))
        suspend { operations.restoreAll(operations.deleteAll(ids)) }
    }

    @Test
    fun `WHEN move of the last operation taken back EXPECT account deleted as before`() = deletedAgain(48_500) {
        val id = write(expense(cash))
        suspend {
            operations.change(setOf(id)) { input(expense(card)) }
            operations.change(setOf(id), putBack = true) { input(expense(cash)) }
        }
    }

    @Test
    fun `WHEN deleted last rule restored EXPECT account deleted as before`() = deletedAgain(50_000) {
        val id = rules.create(monthly(expense(cash)))
        suspend {
            rules.delete(id)
            rules.restore(id)
        }
    }

    @Test
    fun `WHEN move of the last rule taken back EXPECT account deleted as before`() = deletedAgain(50_000) {
        val id = rules.create(monthly(expense(cash)))
        suspend {
            rules.update(id, monthly(expense(card)))
            rules.update(id, monthly(expense(cash)), putBack = true)
        }
    }

    @Test
    fun `WHEN operation restored after its account was changed EXPECT account stays live`() = runTest(dispatcher) {
        // Prepare
        val id = write(expense(cash))
        deletedElsewhere(cash)
        operations.delete(id)
        accounts.update(cash, cashInput.copy(name = "Safe"))
        val expected = mapOf("Card" to 100_000L, "Safe" to 48_500L) to null

        // Do
        operations.restore(id)
        val actual = balances() to deletedAt(cash)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation restored after its account deleted here EXPECT both back`() = runTest(dispatcher) {
        // Prepare
        val id = write(expense(cash))
        operations.delete(id)
        accounts.delete(cash)
        val expected = mapOf("Card" to 100_000L, "Cash" to 48_500L)

        // Do
        operations.restore(id)
        val actual = balances()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the only operation of a deleted account with no start balance deleted and restored EXPECT both back`() = runTest(dispatcher) {
        // Prepare
        val empty = accounts.create(emptyInput)
        val id = write(expense(empty))
        deletedElsewhere(empty)
        operations.delete(id)
        val expected = -1_500L

        // Do
        operations.restore(id)
        val actual = balances()["Empty"]

        // Check
        assertEquals(expected, actual)
    }

    private fun TestScope.emissionsWhile(write: suspend () -> Unit): Int {
        var count = 0
        val job = backgroundScope.launch { accounts.observeAccounts().collect { count++ } }
        runCurrent()
        val writing = backgroundScope.async { write() }
        while (!writing.isCompleted) runCurrent()
        runCurrent()
        job.cancel()
        return count
    }

    @Test
    fun `WHEN an operation written EXPECT the accounts not emitted again`() = runTest(dispatcher) {
        // Prepare
        val expected = 1

        // Do
        val actual = emissionsWhile { write(expense(card)) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted tag is on a live operation EXPECT it alive, editable and found by its import key`() = runTest(dispatcher) {
        // Prepare
        val trip = tags.create(TagInput("trip", archived = false), tripRef)
        val id = operations.create(input(expense(card)).copy(tagIds = setOf(trip)))
        database.tagQueries.softDelete(DELETED_AT, DELETED_AT, trip.value.toString())
        val expected = Triple(listOf("trip"), "edited", null)

        // Do
        operations.update(id, input(expense(card)).copy(comment = "edited", tagIds = setOf(trip)))
        val actual = Triple(
            tags.observeTags().first().map { it.name }, operations.observeOperation(id).first()?.comment,
            tags.findByExternalRef(tripRef)?.meta?.deletedAt,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last operation with a deleted tag deleted EXPECT the tag gone`() = runTest(dispatcher) {
        // Prepare
        val trip = tags.create(TagInput("trip", archived = false))
        val id = operations.create(input(expense(card)).copy(tagIds = setOf(trip)))
        database.tagQueries.softDelete(DELETED_AT, DELETED_AT, trip.value.toString())
        val expected = emptyList<String>()

        // Do
        operations.delete(id)
        val actual = tags.observeTags().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation created with a deleted tag EXPECT TagGone`() = runTest(dispatcher) {
        // Prepare
        val trip = tags.create(TagInput("trip", archived = false))
        tags.delete(trip)

        // Do / Check
        assertFailsWith<DomainException.TagGone> { operations.create(input(expense(card)).copy(tagIds = setOf(trip))) }
    }

    @Test
    fun `WHEN plan of the last operation on another account taken back EXPECT account deleted as before`() = deletedAgain(48_500) {
        val id = write(expense(cash))
        suspend {
            val planned = rules.plan(id, OperationInput(LocalDate(2027, 1, 5), expense(card), null, emptySet()))
            operations.restore(id)
            rules.delete(planned)
        }
    }

    @Test
    fun `WHEN another edit of an account live for good taken back EXPECT account stays live`() = runTest(dispatcher) {
        // Prepare
        val id = write(expense(cash))
        deletedElsewhere(cash)
        operations.delete(id)
        val later = write(expense(cash, 2_000))
        operations.update(later, input(expense(cash, 2_000)).copy(comment = "typo"))
        val expected = null to listOf("CREATE", "UPDATE")

        // Do
        operations.change(setOf(later), putBack = true) { input(expense(cash, 2_000)) }
        val actual = deletedAt(cash) to accountLog(cash)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another edit of a rule on an account live for good taken back EXPECT account stays live`() = runTest(dispatcher) {
        // Prepare
        val id = rules.create(monthly(expense(cash)))
        deletedElsewhere(cash)
        rules.delete(id)
        val later = rules.create(monthly(expense(cash, 2_000)))
        val expected = null to listOf("CREATE", "UPDATE")

        // Do
        rules.update(later, monthly(expense(cash, 2_000)), putBack = true)
        val actual = deletedAt(cash) to accountLog(cash)

        // Check
        assertEquals(expected, actual)
    }
}
