package app.moneta.feature.operations.table

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import app.moneta.feature.operations.table.logic.FieldEdit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val today = LocalDate(2026, 12, 26)
private val day = LocalDate(2026, 12, 20)
private val opened = LocalDate(2026, 1, 1)
private val cardInput = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, opened, null)
private val walletInput = cardInput.copy(name = "Wallet")
private val usdInput = cardInput.copy(name = "Card USD", currency = USD)
private val depositInput = AccountInput("Deposit", AccountType.DEPOSIT, AMD, false, false, 0, opened, null)
private val monthly = RecurrenceRule(LocalDate(2026, 11, 28), null, PeriodUnit.MONTH, 1)

@OptIn(ExperimentalCoroutinesApi::class)
class OperationEditsTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@OperationEditsTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val fixedToday = module { single<TodaySource> { TodaySource { flowOf(today) } } }
    private val application = koinApplication { modules(databaseModule(platform), fixedToday) }
    private val accounts = application.koin.get<AccountRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val payees = application.koin.get<PayeeRepository>()
    private val tags = application.koin.get<TagRepository>()
    private val goals = application.koin.get<SavingsGoalRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val planner = RecurringPlanner(recurring, application.koin.get())
    private val undo = UndoHistory()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val messages = mutableListOf<String>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Dispatchers.resetMain()
        application.close()
    }

    private fun editsWith(repository: OperationRepository = operations): OperationEdits {
        val edits = OperationEdits(repository, accounts, categories, payees, goals, recurring, application.koin.get(), tags, undo, scope)
        scope.launch { edits.messages.collect { messages += it } }
        return edits
    }

    private class Seed(val card: AccountId, val food: CategoryId, val taxi: CategoryId, val shop: PayeeId, val trip: TagId, val home: TagId)

    private suspend fun seed() = Seed(
        card = accounts.create(cardInput),
        food = categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)),
        taxi = categories.create(CategoryInput(null, "Taxi", CategoryKind.EXPENSE, false, null, null)),
        shop = payees.create("Shop"),
        trip = tags.create(TagInput("trip", false)),
        home = tags.create(TagInput("home", false)),
    )

    private suspend fun Seed.lunch(): OperationId =
        operations.create(OperationInput(day, OperationDetails.Expense(card, 150_000, food, shop), "lunch", setOf(trip)))

    private suspend fun stored(id: OperationId): Operation? = operations.observeOperation(id).first()

    private suspend fun input(id: OperationId): OperationInput? = stored(id)?.let { OperationInput(it.date, it.details, it.comment, it.tagIds) }

    private suspend fun awaited(through: LocalDate = today): List<LocalDate> = planner.observe { through }.first().expected.map { it.date }

    @Test
    fun `WHEN family changed the comment after the row was drawn EXPECT category written and the comment kept`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val edits = editsWith()
        operations.update(id, input(id)!!.copy(comment = "dinner"))
        val expected = OperationInput(day, OperationDetails.Expense(seed.card, 150_000, seed.taxi, seed.shop), "dinner", setOf(seed.trip))

        // Do
        edits.apply(id, FieldEdit.SetCategory(seed.taxi))
        advanceUntilIdle()
        val actual = input(id)

        // Check
        assertEquals(expected, actual)
    }

    /** The comment of the family is written right before every [OperationRepository.change]. */
    private fun familyComments(vararg comments: String): OperationRepository {
        val left = comments.toMutableList()
        return object : OperationRepository by operations {
            override suspend fun change(ids: Set<OperationId>, putBack: Boolean, change: (Operation) -> OperationInput?): List<Operation> {
                operations.update(ids.single(), input(ids.single())!!.copy(comment = left.removeAt(0)))
                return operations.change(ids, putBack, change)
            }
        }
    }

    @Test
    fun `WHEN family changes the comment right before the write EXPECT category written and the comment kept`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val edits = editsWith(familyComments("family"))
        val expected = OperationInput(day, OperationDetails.Expense(seed.card, 150_000, seed.taxi, seed.shop), "family", setOf(seed.trip))

        // Do
        edits.apply(id, FieldEdit.SetCategory(seed.taxi))
        advanceUntilIdle()
        val actual = input(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family changes the comment right before the undo is written EXPECT category returned and the comment kept`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        editsWith(familyComments("before", "family")).apply(id, FieldEdit.SetCategory(seed.taxi))
        advanceUntilIdle()
        val expected = OperationInput(day, OperationDetails.Expense(seed.card, 150_000, seed.food, seed.shop), "family", setOf(seed.trip))

        // Do
        undo.undoLast()
        val actual = input(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edit is undone after family changed another field EXPECT only the edited one returned`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        editsWith().apply(id, FieldEdit.SetCategory(seed.taxi))
        advanceUntilIdle()
        operations.update(id, input(id)!!.copy(comment = "dinner", tagIds = setOf(seed.trip, seed.home)))
        val expected = OperationInput(day, OperationDetails.Expense(seed.card, 150_000, seed.food, seed.shop), "dinner", setOf(seed.trip, seed.home))

        // Do
        undo.undoLast()
        val actual = input(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family changed the same field after the edit EXPECT undo refused`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        editsWith().apply(id, FieldEdit.SetComment("mine"))
        advanceUntilIdle()
        operations.update(id, input(id)!!.copy(comment = "theirs"))
        val expected = "theirs" to "Не вернуть: операцию с тех пор изменили"

        // Do
        undo.undoLast()
        val actual = stored(id)?.comment to undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled operation is recategorized EXPECT the mark kept`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        operations.markReconciled(setOf(id))
        val before = stored(id)!!
        val edits = editsWith()
        val expected = Triple(seed.taxi, true, before.copy(details = OperationDetails.Expense(seed.card, 150_000, seed.taxi, seed.shop)))

        // Do
        edits.apply(id, FieldEdit.SetCategory(seed.taxi))
        advanceUntilIdle()
        val after = stored(id)!!
        val actual = Triple((after.details as OperationDetails.Expense).categoryId, after.reconciled, after.copy(meta = before.meta))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount of an operation reconciled meanwhile is committed EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val edits = editsWith()
        operations.markReconciled(setOf(id))
        val before = stored(id)
        val expected = Triple(before, listOf("Операция сверена: сумма, дата и счёт — в форме"), null)

        // Do
        edits.apply(id, FieldEdit.SetAmount(200_000))
        advanceUntilIdle()
        val actual = Triple(stored(id), messages.toList(), undo.notice.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation was reconciled after its amount was edited EXPECT undo refused and the mark kept`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        editsWith().apply(id, FieldEdit.SetAmount(200_000))
        advanceUntilIdle()
        operations.markReconciled(setOf(id))
        val expected = stored(id) to "Не вернуть: операцию с тех пор изменили"

        // Do
        undo.undoLast()
        val actual = stored(id) to undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the value is the same EXPECT no write and no undo step`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val before = stored(id)
        val edits = editsWith()
        val expected = Triple(before, null, emptyList<String>())

        // Do
        listOf(
            FieldEdit.SetComment(" lunch "), FieldEdit.SetCategory(seed.food), FieldEdit.SetAmount(150_000),
            FieldEdit.SetDate(day), FieldEdit.SetAccount(seed.card), FieldEdit.SetTag(seed.trip, on = true),
        ).forEach { edits.apply(id, it) }
        edits.setPayee(id, "SHOP ")
        advanceUntilIdle()
        val actual = Triple(stored(id), undo.notice.value, messages.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is gone EXPECT a message and nothing recorded`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val edits = editsWith()
        operations.delete(id)
        val expected = listOf("Операции больше нет") to null

        // Do
        edits.apply(id, FieldEdit.SetComment("dinner"))
        advanceUntilIdle()
        val actual = messages.toList() to undo.notice.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN write fails EXPECT a message and no undo step`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val broken = object : OperationRepository by operations {
            override suspend fun change(ids: Set<OperationId>, putBack: Boolean, change: (Operation) -> OperationInput?): List<Operation> = throw Error("broken storage")
        }
        val edits = editsWith(broken)
        val expected = listOf("Не удалось сохранить") to null

        // Do
        edits.apply(id, FieldEdit.SetComment("dinner"))
        advanceUntilIdle()
        val actual = messages.toList() to undo.notice.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag was deleted EXPECT a message and nothing written`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        tags.delete(seed.home)
        val before = stored(id)
        val edits = editsWith()
        val expected = Triple(before, listOf("Счёт, категория или метка были удалены"), null)

        // Do
        edits.apply(id, FieldEdit.SetTag(seed.home, on = true))
        advanceUntilIdle()
        val actual = Triple(stored(id), messages.toList(), undo.notice.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category does not suit the operation EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val salary = categories.create(CategoryInput(null, "Salary", CategoryKind.INCOME, false, null, null))
        val old = categories.create(CategoryInput(null, "Old", CategoryKind.EXPENSE, true, null, null))
        val before = stored(id)
        val edits = editsWith()
        val expected = before to List(2) { "Эта категория операции не подходит" }

        // Do
        listOf(salary, old).forEach { edits.apply(id, FieldEdit.SetCategory(it)) }
        advanceUntilIdle()
        val actual = stored(id) to messages.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income gets an expense category EXPECT it written as a refund`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = operations.create(OperationInput(day, OperationDetails.Income(seed.card, 5_000, null, null), null, emptySet()))
        val edits = editsWith()
        val expected = OperationDetails.Income(seed.card, 5_000, seed.food, null)

        // Do
        edits.apply(id, FieldEdit.SetCategory(seed.food))
        advanceUntilIdle()
        val actual = stored(id)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account of another currency or an archived one is chosen EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val dollars = accounts.create(usdInput)
        val old = accounts.create(walletInput.copy(archived = true))
        val before = stored(id)
        val edits = editsWith()
        val expected = before to List(2) { "Этот счёт операции не подходит" }

        // Do
        listOf(dollars, old).forEach { edits.apply(id, FieldEdit.SetAccount(it)) }
        advanceUntilIdle()
        val actual = stored(id) to messages.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is linked to a goal EXPECT its account kept`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val deposit = accounts.create(depositInput)
        val goal = goals.create(deposit, SavingsGoalInput("Trip", 1_000_000, null))
        val id = operations.create(OperationInput(day, OperationDetails.Income(deposit, 5_000, null, null), null, emptySet()))
        goals.link(id, day, goal)
        val before = stored(id)
        val edits = editsWith()
        val expected = before to listOf("Операция связана с целью: счёт меняется в форме")

        // Do
        edits.apply(id, FieldEdit.SetAccount(seed.card))
        advanceUntilIdle()
        val actual = stored(id) to messages.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date after today is chosen EXPECT the operation left as it was`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val before = stored(id)
        val edits = editsWith()
        val expected = Triple(before, listOf("Дату позже сегодняшней ставят в форме"), 0)

        // Do
        edits.apply(id, FieldEdit.SetDate(LocalDate(2026, 12, 27)))
        advanceUntilIdle()
        val actual = Triple(stored(id), messages.toList(), recurring.observeRecurringOperations().first().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every kind gets a new comment and it is undone EXPECT everything else as it was`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val dollars = accounts.create(usdInput)
        val deposit = accounts.create(depositInput)
        val kinds = listOf(
            OperationDetails.Expense(seed.card, 780_000, seed.food, seed.shop, Money(2_000, USD), ConversionSource.IMPORT),
            OperationDetails.Transfer(seed.card, 780_000, dollars, 2_000, null),
            OperationDetails.Transfer(seed.card, 5_000, deposit, 5_000, seed.food),
            OperationDetails.Debt(seed.card, 5_000, DebtDirection.GIVEN, seed.shop, seed.food),
            OperationDetails.Debt(seed.card, 5_000, DebtDirection.RECEIVED, seed.shop),
        )
        val rule = recurring.create(RecurringOperationInput(kinds.last(), null, monthly))
        val ids = kinds.map { operations.create(OperationInput(day, it, "old", setOf(seed.trip, seed.home)), recurringOperationId = rule) }
        operations.markReconciled(ids.toSet())
        val before = ids.map { stored(it)!! }
        val edits = editsWith()
        val expected = before.map { it.copy(comment = "new") } to before

        // Do
        ids.forEach { edits.apply(it, FieldEdit.SetComment("new")) }
        advanceUntilIdle()
        val edited = ids.mapIndexed { index, id -> stored(id)!!.copy(meta = before[index].meta) }
        repeat(ids.size) { undo.undoLast() }
        val undone = ids.mapIndexed { index, id -> stored(id)!!.copy(meta = before[index].meta) }
        val actual = edited to undone

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag is taken off and it is undone after family added another EXPECT both tags`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        editsWith().apply(id, FieldEdit.SetTag(seed.trip, on = false))
        advanceUntilIdle()
        operations.update(id, input(id)!!.copy(tagIds = setOf(seed.home)))
        val expected = setOf(seed.trip, seed.home)

        // Do
        undo.undoLast()
        val actual = stored(id)?.tagIds

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unknown payee is typed EXPECT it created and removed by undo`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val edits = editsWith()
        val expected = Triple(listOf("Bakery", "Shop"), "Новый получатель: Bakery", listOf("Shop") to seed.shop)

        // Do
        edits.setPayee(id, " Bakery ")
        advanceUntilIdle()
        val names = payees.observePayees().first().map { it.name }
        val text = undo.notice.value?.text.orEmpty()
        undo.undoLast()
        val after = payees.observePayees().first().map { it.name } to (stored(id)?.details as OperationDetails.Expense).payeeId
        val actual = Triple(names, text, after)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the payee before the edit was merged since EXPECT undo to bring it back`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val other = payees.create("Bakery")
        val edits = editsWith()
        edits.setPayee(id, "Bakery")
        advanceUntilIdle()
        payees.merge(seed.shop, other)
        val expected = seed.shop to listOf("Bakery", "Shop")

        // Do
        undo.undoLast()
        val actual = (stored(id)?.details as OperationDetails.Expense).payeeId to payees.observePayees().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a payee merged meanwhile is chosen EXPECT it named and nothing written`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val gone = payees.create("Bakery")
        payees.merge(gone, seed.shop)
        val edits = editsWith()
        val expected = listOf("Получатель удалён или объединён с другим") to stored(id)

        // Do
        edits.apply(id, FieldEdit.SetPayee(gone))
        advanceUntilIdle()
        val actual = messages.toList() to stored(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are undone EXPECT the operation named with what it holds again`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val edits = editsWith()
        edits.apply(id, FieldEdit.SetAmount(200_000))
        advanceUntilIdle()
        edits.apply(id, FieldEdit.SetCategory(seed.taxi))
        advanceUntilIdle()
        edits.apply(id, FieldEdit.SetComment(null))
        advanceUntilIdle()
        edits.delete(id)
        advanceUntilIdle()
        val expected = listOf(
            "Вернули: Shop, 2 000 ֏", "Отменено · Комментарий убран, Shop", "Вернули: Shop, Taxi → Food", "Вернули: Shop, 2 000 ֏ → 1 500 ֏",
        )

        // Do
        val actual = List(4) {
            undo.undoLast()
            undo.notice.value?.text?.replace("\u2006\u2060", " ")?.replace('\u00A0', ' ')
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new payee is used by another operation too EXPECT undo leaves it`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        editsWith().setPayee(id, "Bakery")
        advanceUntilIdle()
        val bakery = payees.findByName("Bakery")
        operations.create(OperationInput(day, OperationDetails.Expense(seed.card, 100, null, bakery), null, emptySet()))
        val expected = Triple(seed.shop, bakery, false)

        // Do
        undo.undoLast()
        val actual = Triple((stored(id)?.details as OperationDetails.Expense).payeeId, payees.findByName("Bakery"), undo.notice.value?.canUndo)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee is typed for an operation without one EXPECT no payee made`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val deposit = accounts.create(depositInput)
        val id = operations.create(OperationInput(day, OperationDetails.Transfer(seed.card, 100, deposit, 100, null), null, emptySet()))
        val edits = editsWith()
        val expected = listOf("Shop") to listOf("У перевода нет получателя")

        // Do
        edits.setPayee(id, "Bakery")
        advanceUntilIdle()
        val actual = payees.observePayees().first().map { it.name } to messages.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee is typed in another case EXPECT the existing one used`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = operations.create(OperationInput(day, OperationDetails.Expense(seed.card, 100, null, null), null, emptySet()))
        val edits = editsWith()
        val expected = seed.shop to listOf("Shop")

        // Do
        edits.setPayee(id, "sHOP")
        advanceUntilIdle()
        val actual = (stored(id)?.details as OperationDetails.Expense).payeeId to payees.observePayees().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee field is emptied EXPECT the payee taken off`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val edits = editsWith()
        val expected = OperationDetails.Expense(seed.card, 150_000, seed.food, null)

        // Do
        edits.setPayee(id, " ")
        advanceUntilIdle()
        val actual = stored(id)?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two edits are undone EXPECT both values back in order`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val edits = editsWith()
        edits.apply(id, FieldEdit.SetAmount(200_000))
        edits.apply(id, FieldEdit.SetAmount(300_000))
        advanceUntilIdle()
        val expected = listOf(300_000L, 200_000L, 150_000L)

        // Do
        val actual = List(3) { step ->
            if (step > 0) undo.undoLast()
            (stored(id)?.details as OperationDetails.Expense).amountMinor
        }

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun rent(seed: Seed): OccurrenceKey = OccurrenceKey(
        recurring.create(RecurringOperationInput(OperationDetails.Expense(seed.card, 900_000, seed.food, seed.shop), "rent", monthly)),
        LocalDate(2026, 11, 28),
    )

    @Test
    fun `WHEN occurrence is posted and undone EXPECT it awaited again and no operation left`() = runTest(dispatcher) {
        // Prepare
        val key = rent(seed())
        val edits = editsWith()
        val expected = Triple(emptyList<LocalDate>(), listOf(LocalDate(2026, 11, 28)), 0)

        // Do
        edits.post(key)
        advanceUntilIdle()
        val posted = awaited()
        undo.undoLast()
        val actual = Triple(posted, awaited(), operations.observeOperations().first().size)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment of a past month is posted today EXPECT an operation of the current month linked to the rule`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val key = rent(seed)
        val edits = editsWith()
        val content = OperationInput(today, OperationDetails.Expense(seed.card, 900_000, seed.food, seed.shop), "rent", emptySet())
        val expected = Triple(content, key.recurringOperationId, "Проведено 26 дек")

        // Do
        var posted: OperationId? = null
        edits.post(key, today) { posted = it }
        advanceUntilIdle()
        val operation = operations.observeOperations().first().single()
        val actual = Triple(input(requireNotNull(posted)), operation.recurringOperationId, undo.notice.value?.text)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment of a past month is posted by its plan EXPECT an operation of that month and undo brings it back`() = runTest(dispatcher) {
        // Prepare
        val key = rent(seed())
        val edits = editsWith()
        val planned = LocalDate(2026, 11, 28)
        val expected = listOf(listOf(planned), emptyList(), emptyList(), listOf(planned))

        // Do
        edits.post(key, planned)
        advanceUntilIdle()
        val posted = operations.observeOperations().first().map { it.date } to awaited()
        undo.undoLast()
        val actual = listOf(posted.first, posted.second, operations.observeOperations().first().map { it.date }, awaited())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is posted twice EXPECT one operation`() = runTest(dispatcher) {
        // Prepare
        val key = rent(seed())
        val edits = editsWith()
        val expected = 1 to listOf("Уже проведена")

        // Do
        edits.post(key)
        edits.post(key)
        advanceUntilIdle()
        val actual = operations.observeOperations().first().size to messages.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment needs the form or a coming date is asked EXPECT the form instead of an operation`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val dollars = accounts.create(usdInput)
        val key = rent(seed)
        val exchange = OccurrenceKey(
            recurring.create(RecurringOperationInput(OperationDetails.Transfer(seed.card, 780_000, dollars, 2_000, null), null, monthly)),
            LocalDate(2026, 12, 28),
        )
        val edits = editsWith()
        val expected = 2 to 0

        // Do
        var forms = 0
        edits.post(exchange, onForm = { forms++ })
        edits.post(key, LocalDate(2026, 12, 27), onForm = { forms++ })
        advanceUntilIdle()
        val actual = forms to operations.observeOperations().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payment fills an account with an open goal EXPECT the form that asks for the goal`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val deposit = accounts.create(depositInput)
        goals.create(deposit, SavingsGoalInput("Trip", 1_000_000, null))
        val key = OccurrenceKey(
            recurring.create(RecurringOperationInput(OperationDetails.Transfer(seed.card, 5_000, deposit, 5_000, null), null, monthly)),
            LocalDate(2026, 12, 28),
        )
        val edits = editsWith()
        val expected = 1 to 0

        // Do
        var forms = 0
        edits.post(key, onForm = { forms++ })
        advanceUntilIdle()
        val actual = forms to operations.observeOperations().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is skipped and undone EXPECT it awaited again`() = runTest(dispatcher) {
        // Prepare
        val key = rent(seed())
        val edits = editsWith()
        val expected = emptyList<LocalDate>() to listOf(LocalDate(2026, 11, 28))

        // Do
        edits.skip(key)
        advanceUntilIdle()
        val skipped = awaited()
        undo.undoLast()
        val actual = skipped to awaited()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is skipped twice EXPECT one undo step`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val edits = editsWith()
        edits.apply(id, FieldEdit.SetComment("edited"))
        val key = rent(seed)
        val expected = Triple("edited", "lunch", listOf(LocalDate(2026, 11, 28)))

        // Do
        edits.skip(key)
        edits.skip(key)
        advanceUntilIdle()
        undo.undoLast()
        val afterOne = stored(id)?.comment
        undo.undoLast()
        val actual = Triple(afterOne, stored(id)?.comment, awaited())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a posted operation is changed since EXPECT its undo refused and the operation kept`() = runTest(dispatcher) {
        // Prepare
        val key = rent(seed())
        var posted: OperationId? = null
        editsWith().post(key) { posted = it }
        advanceUntilIdle()
        val id = requireNotNull(posted)
        operations.update(id, input(id)!!.copy(comment = "theirs"))
        val expected = "theirs" to "Не вернуть: запись с тех пор изменили"

        // Do
        undo.undoLast()
        val actual = stored(id)?.comment to undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a posted operation is changed here and both steps are undone EXPECT it gone`() = runTest(dispatcher) {
        // Prepare
        val key = rent(seed())
        val edits = editsWith()
        var posted: OperationId? = null
        edits.post(key) { posted = it }
        advanceUntilIdle()
        edits.apply(requireNotNull(posted), FieldEdit.SetComment("mine"))
        advanceUntilIdle()
        val expected = null

        // Do
        undo.undoLast()
        undo.undoLast()
        val actual = stored(requireNotNull(posted))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two operations are deleted in a row EXPECT two steps that bring both back`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val first = seed.lunch()
        val second = seed.lunch()
        val edits = editsWith()
        val expected = listOf(emptySet(), setOf(second), setOf(first, second))

        // Do
        edits.delete(first)
        edits.delete(second)
        advanceUntilIdle()
        val actual = List(3) { step ->
            if (step > 0) undo.undoLast()
            operations.observeOperations().first().mapTo(mutableSetOf()) { it.id }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a deletion is undone at once and deleted again EXPECT every step to find the operation`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val edits = editsWith()
        edits.apply(id, FieldEdit.SetComment("edited"))
        edits.delete(id)
        advanceUntilIdle()
        val expected = "lunch"

        // Do
        undo.undoLast()
        undo.undoLast()
        val actual = stored(id)?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an operation of a goal posted from a rule is deleted and brought back EXPECT both links kept`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val deposit = accounts.create(depositInput)
        val goal = goals.create(deposit, SavingsGoalInput("Trip", 1_000_000, null))
        val rule = recurring.create(RecurringOperationInput(OperationDetails.Transfer(seed.card, 5_000, deposit, 5_000, null), null, monthly))
        val id = recurring.post(rule, LocalDate(2026, 11, 28), OperationInput(today, OperationDetails.Transfer(seed.card, 5_000, deposit, 5_000, null), null, emptySet()))
        goals.link(id, today, goal)
        val before = stored(id)
        val expected = listOf(listOf(LocalDate(2026, 11, 28)), emptyList<LocalDate>(), goal, before)

        // Do
        editsWith().delete(id)
        advanceUntilIdle()
        val deleted = awaited()
        undo.undoLast()
        val actual = listOf(deleted, awaited(), goals.goalOf(id), stored(id)?.copy(meta = before!!.meta))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family has changed and deleted the operation again EXPECT the undo to leave it deleted`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        editsWith().delete(id)
        advanceUntilIdle()
        operations.restore(id)
        operations.update(id, input(id)!!.copy(comment = "family"))
        operations.delete(id)
        val expected = null to "Не вернуть: операцию с тех пор изменили"

        // Do
        undo.undoLast()
        val actual = stored(id) to undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the operation is already deleted elsewhere EXPECT a message and no step`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        operations.delete(id)
        val edits = editsWith()
        val expected = listOf("Операции больше нет") to null

        // Do
        edits.delete(id)
        advanceUntilIdle()
        val actual = messages.toList() to undo.notice.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the envelope of a transfer to a deposit is taken off EXPECT the free money named`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val deposit = accounts.create(depositInput)
        val id = operations.create(OperationInput(day, OperationDetails.Transfer(seed.card, 5_000, deposit, 5_000, seed.food), null, emptySet()))
        val edits = editsWith()
        val expected = "Категория: Из свободных"

        // Do
        edits.apply(id, FieldEdit.SetCategory(null))
        advanceUntilIdle()
        val actual = undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a posted occurrence is skipped EXPECT a message and no step`() = runTest(dispatcher) {
        // Prepare
        val key = rent(seed())
        val edits = editsWith()
        edits.post(key)
        advanceUntilIdle()
        val step = undo.notice.value
        val expected = listOf("Уже проведена") to step

        // Do
        edits.skip(key)
        advanceUntilIdle()
        val actual = messages.toList() to undo.notice.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reading back a posted operation fails EXPECT it posted with its undo step`() = runTest(dispatcher) {
        // Prepare
        val key = rent(seed())
        val broken = object : OperationRepository by operations {
            override fun observeOperation(id: OperationId): Flow<Operation?> = flow { error("The database is busy") }
        }
        var posted: OperationId? = null
        val expected = Triple(true, "Проведено 26 дек", emptyList<String>())

        // Do
        editsWith(broken).post(key) { posted = it }
        advanceUntilIdle()
        val actual = Triple(posted != null, undo.notice.value?.text, messages.toList())

        // Check
        assertEquals(expected, actual)
    }

    /** Every change takes a second. */
    private fun slow(): OperationRepository = object : OperationRepository by operations {
        override suspend fun change(ids: Set<OperationId>, putBack: Boolean, change: (Operation) -> OperationInput?): List<Operation> {
            delay(1_000)
            return operations.change(ids, putBack, change)
        }

        override suspend fun delete(id: OperationId) {
            delay(1_000)
            operations.delete(id)
        }
    }

    @Test
    fun `WHEN Ctrl+Z comes before the edit is written EXPECT that edit taken back and the one before kept`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val edits = editsWith(slow())
        edits.apply(id, FieldEdit.SetComment("before"))
        advanceUntilIdle()
        val expected = Triple(true, 150_000L, "before")

        // Do
        edits.apply(id, FieldEdit.SetAmount(200_000))
        val taken = edits.undoAfterWrites()
        advanceUntilIdle()
        val stored = stored(id)
        val actual = Triple(taken, (stored?.details as OperationDetails.Expense).amountMinor, stored.comment)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write waited for is refused, fails or changes nothing EXPECT the edit before kept`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        var broken = false
        val repository = object : OperationRepository by operations {
            override suspend fun change(ids: Set<OperationId>, putBack: Boolean, change: (Operation) -> OperationInput?): List<Operation> {
                check(!broken) { "The disk is full" }
                return operations.change(ids, putBack, change)
            }
        }
        val edits = editsWith(repository)
        edits.apply(id, FieldEdit.SetComment("before"))
        advanceUntilIdle()
        val expected = List(3) { true to "before" }

        // Do
        val actual = listOf(
            { edits.apply(id, FieldEdit.SetDate(LocalDate(2027, 1, 1))) },
            { edits.apply(id, FieldEdit.SetComment("before")) },
            {
                broken = true
                edits.apply(id, FieldEdit.SetAmount(200_000))
            },
        ).map { edit ->
            edit()
            val taken = edits.undoAfterWrites()
            advanceUntilIdle()
            taken to stored(id)?.comment
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z comes twice after two edits under way EXPECT both taken back and the one before kept`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val edits = editsWith(slow())
        edits.apply(id, FieldEdit.SetComment("before"))
        advanceUntilIdle()
        val expected = OperationInput(day, OperationDetails.Expense(seed.card, 150_000, seed.food, seed.shop), "before", setOf(seed.trip))

        // Do
        edits.apply(id, FieldEdit.SetAmount(200_000))
        edits.apply(id, FieldEdit.SetAmount(300_000))
        edits.undoAfterWrites()
        edits.undoAfterWrites()
        advanceUntilIdle()
        val actual = input(id)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN another edit follows Ctrl+Z EXPECT it kept`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val edits = editsWith(slow())
        val expected = 150_000L to "after"

        // Do
        edits.apply(id, FieldEdit.SetAmount(200_000))
        edits.undoAfterWrites()
        edits.apply(id, FieldEdit.SetComment("after"))
        advanceUntilIdle()
        val stored = stored(id)
        val actual = (stored?.details as OperationDetails.Expense).amountMinor to stored.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows a deletion at once EXPECT the operation back and the edit before kept`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val edits = editsWith(slow())
        edits.apply(id, FieldEdit.SetComment("before"))
        advanceUntilIdle()
        val expected = "before"

        // Do
        edits.delete(id)
        edits.undoAfterWrites()
        advanceUntilIdle()
        val actual = stored(id)?.comment

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN Ctrl+Z follows posting, skipping and a payee at once EXPECT each taken back`() = runTest(dispatcher) {
        // Prepare
        val seed = seed()
        val id = seed.lunch()
        val key = rent(seed)
        val edits = editsWith(slow())
        edits.apply(id, FieldEdit.SetComment("before"))
        advanceUntilIdle()
        val expected = List(3) { listOf(LocalDate(2026, 11, 28)) to OperationInput(day, OperationDetails.Expense(seed.card, 150_000, seed.food, seed.shop), "before", setOf(seed.trip)) }

        // Do
        val actual = listOf({ edits.post(key) }, { edits.skip(key) }, { edits.setPayee(id, "Bakery") }).map { act ->
            act()
            edits.undoAfterWrites()
            advanceUntilIdle()
            awaited() to operations.observeOperations().first().single().let { OperationInput(it.date, it.details, it.comment, it.tagIds) }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing is under way EXPECT Ctrl+Z left to the shell`() = runTest(dispatcher) {
        // Prepare
        val id = seed().lunch()
        val edits = editsWith()
        edits.apply(id, FieldEdit.SetComment("before"))
        advanceUntilIdle()
        val expected = false to "before"

        // Do
        val taken = edits.undoAfterWrites()
        advanceUntilIdle()
        val actual = taken to stored(id)?.comment

        // Check
        assertEquals(expected, actual)
    }
}
