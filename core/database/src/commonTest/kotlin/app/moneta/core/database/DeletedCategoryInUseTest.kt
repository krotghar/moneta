package app.moneta.core.database

import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlBudgetRepository
import app.moneta.core.database.repository.SqlCategoryRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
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
private val month = YearMonth(2026, 12)
private val giftsInput = CategoryInput(null, "Gifts", CategoryKind.EXPENSE, archived = false, color = null, icon = null)
private val giftsRef = ExternalRef(ExternalSource.ZENMONEY, "category-1")

/** A category deleted by another device, which did not know of its operations or of the money allocated to it. */
class DeletedCategoryInUseTest {
    private var time = DELETED_AT + 1_000
    private val driver = newTestDriver()
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = Instant.fromEpochMilliseconds(time++)
    }
    private val writer = RecordWriter(database, clock, { AuthorId(Uuid.NIL) }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, Uuid::random, dispatcher)
    private val categories = SqlCategoryRepository(database, writer, Uuid::random, dispatcher)
    private val operations = SqlOperationRepository(database, writer, Uuid::random, dispatcher)
    private val rules = SqlRecurringOperationRepository(database, writer, Uuid::random, dispatcher)
    private val budget = SqlBudgetRepository(database, writer, Uuid::random, dispatcher)
    private var card: AccountId by Delegates.notNull()
    private var gifts: CategoryId by Delegates.notNull()

    @BeforeTest
    fun setUp() = runTest(dispatcher) {
        card = accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 100_000, day, null))
        gifts = categories.create(giftsInput, giftsRef)
    }

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    /** As a sync does: past the check of the repository. */
    private fun deletedElsewhere(id: CategoryId) = database.categoryQueries.softDelete(DELETED_AT, DELETED_AT, id.value.toString())

    private suspend fun shown(): List<Pair<CategoryId, String>> =
        categories.observeCategories().first().filter { !it.isSystem }.map { it.id to it.name }

    private fun expense(category: CategoryId?) = OperationInput(day, OperationDetails.Expense(card, 1_500, category, null), null, emptySet())

    private suspend fun allocate(amount: Long) = budget.setAllocations(listOf(AllocationChange(gifts, month, Money(amount, AMD))))

    private fun shownWith(prepare: suspend () -> Unit) = runTest(dispatcher) {
        // Prepare
        prepare()
        val expected = Triple(true, "Gifts", null)

        // Do
        deletedElsewhere(gifts)
        val one = categories.observeCategory(gifts).first()
        val actual = Triple(gifts to "Gifts" in shown(), one?.name, one?.meta?.deletedAt)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted category has an operation EXPECT it alive`() = shownWith { operations.create(expense(gifts)) }

    @Test
    fun `WHEN deleted category has a rule EXPECT it alive`() = shownWith {
        rules.create(monthly(gifts))
    }

    @Test
    fun `WHEN deleted category has money allocated EXPECT it alive`() = shownWith { allocate(6_000) }

    @Test
    fun `WHEN deleted category has a live subcategory EXPECT it alive`() =
        shownWith { categories.create(giftsInput.copy(parentId = gifts, name = "Birthday")) }

    @Test
    fun `WHEN deleted category has a deleted subcategory with an operation EXPECT it alive`() = shownWith {
        val birthday = categories.create(giftsInput.copy(parentId = gifts, name = "Birthday"))
        operations.create(expense(birthday))
        deletedElsewhere(birthday)
    }

    @Test
    fun `WHEN deleted category has a deleted subcategory with money allocated EXPECT it alive`() = shownWith {
        val birthday = categories.create(giftsInput.copy(parentId = gifts, name = "Birthday"))
        budget.setAllocations(listOf(AllocationChange(birthday, month, Money(6_000, AMD))))
        deletedElsewhere(birthday)
    }

    private fun monthly(category: CategoryId) =
        RecurringOperationInput(expense(category).details, null, RecurrenceRule(day, null, PeriodUnit.MONTH, 1, monthDay = 1))

    @Test
    fun `WHEN deleted category has a deleted subcategory with a rule EXPECT it alive`() = shownWith {
        val birthday = categories.create(giftsInput.copy(parentId = gifts, name = "Birthday"))
        rules.create(monthly(birthday))
        deletedElsewhere(birthday)
    }

    @Test
    fun `WHEN deleted category has only a zero allocated and a deleted operation EXPECT it gone`() = runTest(dispatcher) {
        // Prepare
        allocate(0)
        operations.delete(operations.create(expense(gifts)))
        val expected = emptyList<Pair<CategoryId, String>>() to null

        // Do
        deletedElsewhere(gifts)
        val actual = shown() to categories.observeCategory(gifts).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the last operation of a deleted category with money allocated deleted EXPECT it still alive`() = runTest(dispatcher) {
        // Prepare
        allocate(6_000)
        val id = operations.create(expense(gifts))
        deletedElsewhere(gifts)
        val expected = listOf(gifts to "Gifts")

        // Do
        operations.delete(id)
        val actual = shown()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the money of a deleted category without operations is freed EXPECT it gone`() = runTest(dispatcher) {
        // Prepare
        allocate(6_000)
        deletedElsewhere(gifts)
        val expected = emptyList<Pair<CategoryId, String>>()

        // Do
        allocate(0)
        val actual = shown()

        // Check
        assertEquals(expected, actual)
    }

    private fun keptBySubcategory(use: suspend (CategoryId) -> Unit) = runTest(dispatcher) {
        // Prepare
        val birthday = categories.create(giftsInput.copy(parentId = gifts, name = "Birthday"))
        use(birthday)
        deletedElsewhere(birthday)

        // Do / Check
        assertFailsWith<DomainException.Conflict> { categories.delete(gifts) }
    }

    @Test
    fun `WHEN category with a deleted subcategory with an operation is deleted EXPECT Conflict`() = keptBySubcategory { operations.create(expense(it)) }

    @Test
    fun `WHEN category with a deleted subcategory with a rule is deleted EXPECT Conflict`() = keptBySubcategory { rules.create(monthly(it)) }

    @Test
    fun `WHEN category with a deleted subcategory with money allocated is deleted EXPECT Conflict`() =
        keptBySubcategory { budget.setAllocations(listOf(AllocationChange(it, month, Money(6_000, AMD)))) }

    @Test
    fun `WHEN deleted category in use is restored EXPECT it live, its own name not in the way`() = runTest(dispatcher) {
        // Prepare
        operations.create(expense(gifts))
        deletedElsewhere(gifts)
        val expected = null

        // Do
        categories.restore(gifts)
        val actual = database.categoryQueries.selectByIdIncludingDeleted(gifts.value.toString()).executeAsOne().deleted_at

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN all money of a deleted subcategory is moved to its deleted parent EXPECT it there`() = runTest(dispatcher) {
        // Prepare
        val birthday = categories.create(giftsInput.copy(parentId = gifts, name = "Birthday"))
        budget.setAllocations(listOf(AllocationChange(birthday, month, Money(6_000, AMD))))
        deletedElsewhere(birthday)
        deletedElsewhere(gifts)
        val expected = mapOf(birthday to 0L, gifts to 6_000L)

        // Do
        budget.setAllocations(listOf(AllocationChange(birthday, month, Money(0, AMD)), AllocationChange(gifts, month, Money(6_000, AMD))))
        val actual = budget.observeAllocations(month, month).first().associate { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation of a deleted category edited EXPECT written`() = runTest(dispatcher) {
        // Prepare
        val id = operations.create(expense(gifts))
        deletedElsewhere(gifts)
        val expected = "roses"

        // Do
        operations.update(id, expense(gifts).copy(comment = "roses"))
        val actual = operations.observeOperation(id).first()?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation created with a deleted category without operations EXPECT CategoryGone`() = runTest(dispatcher) {
        // Prepare
        categories.delete(gifts)

        // Do / Check
        assertFailsWith<DomainException.CategoryGone> { operations.create(expense(gifts)) }
    }

    /** A new category took the name meanwhile: the two stay apart, the live one first. */
    private fun backBesideNamesake(leaveAndReturn: suspend (OperationId, suspend () -> CategoryId) -> CategoryId) = runTest(dispatcher) {
        // Prepare
        val id = operations.create(expense(gifts))

        // Do
        val namesake = leaveAndReturn(id) {
            categories.delete(gifts)
            categories.create(giftsInput)
        }

        // Check
        val expected = listOf(namesake to "Gifts", gifts to "Gifts") to expense(gifts).details
        val actual = shown() to operations.observeOperation(id).first()?.details
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation restored after a namesake took the place of its category EXPECT its own category back`() = backBesideNamesake { id, replace ->
        operations.delete(id)
        replace().also { operations.restore(id) }
    }

    @Test
    fun `WHEN change of category taken back after a namesake took the place EXPECT its own category back`() = backBesideNamesake { id, replace ->
        operations.update(id, expense(null))
        replace().also { operations.change(setOf(id), putBack = true) { expense(gifts) } }
    }

    @Test
    fun `WHEN deleted category in use searched by its import key EXPECT it alive`() = runTest(dispatcher) {
        // Prepare
        operations.create(expense(gifts))
        deletedElsewhere(gifts)
        val expected = gifts to null

        // Do
        val found = categories.findByExternalRef(giftsRef)
        val actual = found?.id to found?.meta?.deletedAt

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation written EXPECT the categories not emitted again`() = runTest(dispatcher) {
        // Prepare
        var emissions = 0
        val job = backgroundScope.launch { categories.observeCategories().collect { emissions++ } }
        runCurrent()
        val expected = 1

        // Do
        val writing = backgroundScope.async { operations.create(expense(gifts)) }
        while (!writing.isCompleted) runCurrent()
        runCurrent()
        val actual = emissions
        job.cancel()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category edited under a deleted parent without references EXPECT CategoryGone`() = runTest(dispatcher) {
        // Prepare
        val birthday = categories.create(giftsInput.copy(name = "Birthday"))
        categories.delete(gifts)

        // Do / Check
        assertFailsWith<DomainException.CategoryGone> { categories.update(birthday, giftsInput.copy(parentId = gifts, name = "Birthday")) }
    }
}
