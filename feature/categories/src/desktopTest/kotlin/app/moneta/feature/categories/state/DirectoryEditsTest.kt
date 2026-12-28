package app.moneta.feature.categories.state

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

private val food = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val wallet = AccountInput("Wallet", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null)

@OptIn(ExperimentalCoroutinesApi::class)
class DirectoryEditsTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@DirectoryEditsTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val categories = application.koin.get<CategoryRepository>()
    private val tags = application.koin.get<TagRepository>()
    private val payees = application.koin.get<PayeeRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val history = UndoHistory()
    private val edits = DirectoryEdits(categories, tags, payees, history)

    @AfterTest
    fun tearDown() {
        application.close()
    }

    private suspend fun categoryNames() = categories.observeCategories().first().filter { !it.isSystem }.map { it.name }

    private suspend fun tagList() = tags.observeTags().first().map { it.name to it.archived }

    private suspend fun payeeNames() = payees.observePayees().first().map { it.name }.sorted()

    private suspend fun spend(payee: PayeeId) {
        val account = accounts.observeAccounts().first().firstOrNull()?.id ?: accounts.create(wallet)
        operations.create(OperationInput(LocalDate(2026, 3, 1), OperationDetails.Expense(account, 1_000, null, payee), null, emptySet()))
    }

    private suspend fun payeesOfOperations() =
        operations.observeOperations(OperationFilter()).first().map { (it.details as OperationDetails.Expense).payeeId }.toSet()

    @Test
    fun `WHEN created category taken back EXPECT it deleted`() = runTest(dispatcher) {
        // Prepare
        edits.createCategory(food)

        // Do
        history.undoLast()
        val actual = categoryNames()

        // Check
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN deleted category taken back EXPECT the same record again`() = runTest(dispatcher) {
        // Prepare
        val id = categories.create(food)
        edits.deleteCategory(id)

        // Do
        history.undoLast()
        val actual = categories.observeCategories().first().filter { !it.isSystem }.map { it.id }

        // Check
        assertEquals(listOf(id), actual)
    }

    @Test
    fun `WHEN edit taken back after a family edit EXPECT only the fields still as written restored`() = runTest(dispatcher) {
        // Prepare
        val id = categories.create(food)
        edits.updateCategory(id, food, food.copy(name = "Meals", icon = "pets"))
        categories.update(id, food.copy(name = "Family", icon = "pets"))
        val expected = food.copy(name = "Family")

        // Do
        history.undoLast()
        val actual = categories.observeCategory(id).first()?.toInput()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN name of a deleted category is taken before the undo EXPECT refusal that keeps the step`() = runTest(dispatcher) {
        // Prepare
        val id = categories.create(food)
        edits.deleteCategory(id)
        val double = categories.create(food)

        // Do
        history.undoLast()
        val refusal = history.notice.value?.let { it.text to it.isRetry }
        categories.delete(double)
        history.undoLast()
        val actual = refusal to categories.observeCategories().first().filter { !it.isSystem }.map { it.id }

        // Check
        assertEquals(("Не вернуть: «Food» уже есть" to true) to listOf(id), actual)
    }

    @Test
    fun `WHEN hidden tag taken back EXPECT it shown with the name the family gave`() = runTest(dispatcher) {
        // Prepare
        val id = tags.create(TagInput("Trip", archived = false))
        edits.setTagHidden(id, true)
        tags.update(id, TagInput("Travel", archived = true))

        // Do
        history.undoLast()
        val actual = tagList()

        // Check
        assertEquals(listOf("Travel" to false), actual)
    }

    @Test
    fun `WHEN tag created, renamed and deleted are taken back one by one EXPECT each state back`() = runTest(dispatcher) {
        // Prepare
        val id = edits.createTag("Trip")
        edits.renameTag(id, "Travel")
        edits.deleteTag(id)
        val expected = listOf(listOf("Travel" to false), listOf("Trip" to false), emptyList())

        // Do
        val actual = List(3) {
            history.undoLast()
            tagList()
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rename and deletion of a payee taken back EXPECT the old name again`() = runTest(dispatcher) {
        // Prepare
        val id = payees.create("Shop")
        edits.renamePayee(id, "Store")
        edits.deletePayee(id)

        // Do
        history.undoLast()
        history.undoLast()
        val actual = payeeNames()

        // Check
        assertEquals(listOf("Shop"), actual)
    }

    @Test
    fun `WHEN several payees merged and taken back once EXPECT each with its operations`() = runTest(dispatcher) {
        // Prepare
        val into = payees.create("Shop")
        val first = payees.create("Shop 1")
        val second = payees.create("Shop 2")
        spend(first)
        spend(second)
        edits.mergePayees(listOf(first, second), into)

        // Do
        history.undoLast()
        val actual = payeeNames() to payeesOfOperations()

        // Check
        assertEquals(listOf("Shop", "Shop 1", "Shop 2") to setOf<PayeeId?>(first, second), actual)
    }

    @Test
    fun `WHEN a later payee of a merge is gone EXPECT the merged ones kept as a step and a notice`() = runTest(dispatcher) {
        // Prepare
        val into = payees.create("Shop")
        val first = payees.create("Shop 1")
        val notices = mutableListOf<String>()
        backgroundScope.launch { edits.notices.collect { notices += it } }

        // Do
        edits.mergePayees(listOf(first, PayeeId(Uuid.fromLongs(1, 2))), into)
        runCurrent()
        val afterMerge = payeeNames()
        history.undoLast()
        runCurrent()
        val actual = Triple(notices.toList(), afterMerge, payeeNames())

        // Check
        assertEquals(Triple(listOf("Объединены не все"), listOf("Shop"), listOf("Shop", "Shop 1")), actual)
    }

    @Test
    fun `WHEN payee of a moved operation changed before the undo EXPECT it left and counted`() = runTest(dispatcher) {
        // Prepare
        val into = payees.create("Shop")
        val from = payees.create("Shop 1")
        val other = payees.create("Other")
        spend(from)
        edits.mergePayees(listOf(from), into)
        val operation = operations.observeOperations(OperationFilter()).first().single()
        operations.update(
            operation.id,
            OperationInput(operation.date, (operation.details as OperationDetails.Expense).copy(payeeId = other), null, emptySet()),
        )

        // Do
        history.undoLast()
        val actual = history.notice.value?.let { it.text to it.canUndo } to payeesOfOperations()

        // Check
        assertEquals(("Возвращено не всё: у 1 получатель с тех пор изменён" to false) to setOf<PayeeId?>(other), actual)
    }

    /** «Shop 1» and «Shop 2» merged into «Shop», each with an operation; the three ids. */
    private suspend fun mergedTwo(): Triple<PayeeId, PayeeId, PayeeId> {
        val into = payees.create("Shop")
        val first = payees.create("Shop 1")
        val second = payees.create("Shop 2")
        spend(first)
        spend(second)
        edits.mergePayees(listOf(first, second), into)
        return Triple(into, first, second)
    }

    @Test
    fun `WHEN name of one of two merged payees is taken EXPECT the other returned and the step done`() = runTest(dispatcher) {
        // Prepare
        val (into, _, second) = mergedTwo()
        payees.create("Shop 1")

        // Do
        history.undoLast()
        val actual = history.notice.value?.let { it.text to it.canUndo } to payeesOfOperations()

        // Check
        assertEquals(("Возвращено не всё: «Shop 1» уже есть" to false) to setOf<PayeeId?>(into, second), actual)
    }

    @Test
    fun `WHEN names of both merged payees are taken EXPECT refusal and both returned on a later try`() = runTest(dispatcher) {
        // Prepare
        val (_, first, second) = mergedTwo()
        val doubles = listOf(payees.create("Shop 1"), payees.create("Shop 2"))

        // Do
        history.undoLast()
        val refusal = history.notice.value?.let { it.text to it.isRetry }
        doubles.forEach { payees.delete(it) }
        history.undoLast()
        val actual = refusal to payeesOfOperations()

        // Check
        assertEquals(("Не вернуть: «Shop 2», «Shop 1» уже есть" to true) to setOf<PayeeId?>(first, second), actual)
    }

    @Test
    fun `WHEN family changed kind and colour after an edit EXPECT the undo to keep theirs`() = runTest(dispatcher) {
        // Prepare
        val before = food.copy(color = 1)
        val after = before.copy(name = "Meals", kind = CategoryKind.BOTH, color = 2)
        val id = categories.create(before)
        edits.updateCategory(id, before, after)
        categories.update(id, after.copy(kind = CategoryKind.INCOME, color = 3))

        // Do
        history.undoLast()
        val actual = categories.observeCategory(id).first()?.toInput()

        // Check
        assertEquals(before.copy(kind = CategoryKind.INCOME, color = 3), actual)
    }

    @Test
    fun `WHEN family moved the category to another group after an edit EXPECT the undo to keep the group`() = runTest(dispatcher) {
        // Prepare
        val home = categories.create(food.copy(name = "Home"))
        val car = categories.create(food.copy(name = "Car"))
        val id = categories.create(food)
        val after = food.copy(parentId = home, name = "Meals")
        edits.updateCategory(id, food, after)
        categories.update(id, after.copy(parentId = car))

        // Do
        history.undoLast()
        val actual = categories.observeCategory(id).first()?.toInput()

        // Check
        assertEquals(food.copy(parentId = car), actual)
    }

    @Test
    fun `WHEN family renamed the payee after a rename EXPECT undo refused and their name kept`() = runTest(dispatcher) {
        // Prepare
        val id = payees.create("Shop")
        edits.renamePayee(id, "Market")
        payees.rename(id, "Bazaar")
        val expected = "Не вернуть: с тех пор изменили" to true

        // Do
        history.undoLast()
        val actual = history.notice.value?.text to (payees.findByName("Bazaar") == id)

        // Check
        assertEquals(expected, actual)
    }

    /** «Подарки» are deleted by another device and seen only because of their subcategory. */
    private fun parentBack(leave: suspend (CategoryId) -> Unit) = runTest(dispatcher) {
        // Prepare
        val gifts = categories.create(food.copy(name = "Подарки"))
        val birthdays = categories.create(food.copy(parentId = gifts, name = "Дни рождения"))
        application.koin.get<MonetaDatabase>().categoryQueries.softDelete(1, 1, gifts.value.toString())
        suspend fun shown() = categories.observeCategories().first().filter { !it.isSystem }.associate { it.id to it.parentId }
        val expected = false to mapOf(gifts to null, birthdays to gifts)

        // Do
        leave(birthdays)
        val without = gifts in shown()
        history.undoLast()
        val actual = without to shown()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the only subcategory of a deleted category is deleted and taken back EXPECT both back`() = parentBack { edits.deleteCategory(it) }

    @Test
    fun `WHEN the only subcategory of a deleted category is moved out and taken back EXPECT both as before`() = parentBack { id ->
        val before = categories.observeCategory(id).first()!!.let { CategoryInput(it.parentId, it.name, it.kind, it.archived, it.color, it.icon) }
        edits.updateCategory(id, before, before.copy(parentId = null))
    }

    @Test
    fun `WHEN one subcategory of a deleted category is deleted, the other moved out and both taken back EXPECT all as before`() = runTest(dispatcher) {
        // Prepare
        val gifts = categories.create(food.copy(name = "Подарки"))
        val birthdays = categories.create(food.copy(parentId = gifts, name = "Дни рождения"))
        val weddings = categories.create(food.copy(parentId = gifts, name = "Свадьбы"))
        val queries = application.koin.get<MonetaDatabase>().categoryQueries
        queries.softDelete(1, 1, gifts.value.toString())
        suspend fun shown() = categories.observeCategories().first().filter { !it.isSystem }.associate { it.id to it.parentId }
        fun deletedAt() = queries.selectByIdIncludingDeleted(gifts.value.toString()).executeAsOne().deleted_at
        val before = shown() to deletedAt()
        val expected = false to before

        // Do
        edits.deleteCategory(birthdays)
        val under = food.copy(parentId = gifts, name = "Свадьбы")
        edits.updateCategory(weddings, under, under.copy(parentId = null))
        val without = gifts in shown()
        history.undoLast()
        history.undoLast()
        val actual = without to (shown() to deletedAt())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a deleted category came back with its subcategory that goes again EXPECT it gone again`() = runTest(dispatcher) {
        // Prepare
        val gifts = categories.create(food.copy(name = "Подарки"))
        val birthdays = categories.create(food.copy(parentId = gifts, name = "Дни рождения"))
        application.koin.get<MonetaDatabase>().categoryQueries.softDelete(1, 1, gifts.value.toString())
        edits.deleteCategory(birthdays)
        history.undoLast()
        val back = categoryNames()
        val expected = listOf("Дни рождения", "Подарки") to emptyList<String>()

        // Do
        categories.delete(birthdays)
        val actual = back to categoryNames()

        // Check
        assertEquals(expected, actual)
    }
}
