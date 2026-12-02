package app.moneytracker.feature.categories.state

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.recurring.RecurrenceRule
import app.moneytracker.core.model.recurring.RecurringOperationInput
import app.moneytracker.core.model.common.PeriodUnit
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.model.tag.TagInput
import app.moneytracker.feature.categories.logic.CategorySegment
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val transportInput = CategoryInput(null, "Transport", CategoryKind.EXPENSE, false, null, null)

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryViewModelsTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@CategoryViewModelsTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val categories = application.koin.get<CategoryRepository>()
    private val tags = application.koin.get<TagRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val budget = application.koin.get<BudgetRepository>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        application.close()
    }

    @Test
    fun `WHEN category saved from the new form EXPECT it is created with the form values`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setName("Snacks")
        viewModel.setColor(2)
        viewModel.setIcon("restaurant")

        // Do
        viewModel.save()
        advanceUntilIdle()
        val created = categories.observeCategories().first().single { !it.isSystem }
        val actual = CategoryInput(created.parentId, created.name, created.kind, created.archived, created.color, created.icon)

        // Check
        assertEquals(CategoryInput(null, "Snacks", CategoryKind.EXPENSE, false, 2, "restaurant"), actual)
    }

    @Test
    fun `WHEN new subcategory is saved without a chosen icon EXPECT it is created without icon and colour`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, food, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setName("Cafe")

        // Do
        viewModel.save()
        advanceUntilIdle()
        val created = categories.observeCategories().first().single { it.name == "Cafe" }
        val actual = CategoryInput(created.parentId, created.name, created.kind, created.archived, created.color, created.icon)

        // Check
        assertEquals(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, null), actual)
    }

    @Test
    fun `WHEN subcategory without an icon is opened EXPECT the form has no icon`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val cafe = categories.create(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, null))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, cafe, null, null)
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as CategoryEditorState.Ready).form.icon

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN subcategory with the placeholder icon is opened EXPECT the form has no icon`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val cafe = categories.create(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, "category"))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, cafe, null, null)
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as CategoryEditorState.Ready).form.icon

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN the chosen icon of a subcategory is tapped again EXPECT the choice is cleared`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, food, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setIcon("restaurant")

        // Do
        viewModel.setIcon("restaurant")
        advanceUntilIdle()
        val actual = (viewModel.state.value as CategoryEditorState.Ready).form.icon

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN the chosen icon of a top level category is tapped again EXPECT it stays chosen`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setIcon("restaurant")

        // Do
        viewModel.setIcon("restaurant")
        advanceUntilIdle()
        val actual = (viewModel.state.value as CategoryEditorState.Ready).form.icon

        // Check
        assertEquals("restaurant", actual)
    }

    @Test
    fun `WHEN category with children gets a parent EXPECT top level only message`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        categories.create(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, null))
        val transport = categories.create(transportInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setParent(transport)
        val expected = "У категории есть подкатегории — она может быть только верхнего уровня"

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category with subcategories deleted EXPECT archive hint message and category kept`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        categories.create(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, null))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        val expected = "Категорию нельзя удалить: в ней есть операции или подкатегории. Её можно отправить в архив."

        // Do
        viewModel.delete()
        advanceUntilIdle()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory form opened with a parent EXPECT parent and its kind preset`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, food, CategoryKind.INCOME)
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val form = (viewModel.state.value as CategoryEditorState.Ready).form

        // Check
        assertEquals(food to CategoryKind.EXPENSE, form.parentId to form.kind)
    }

    @Test
    fun `WHEN tag used by an operation deleted EXPECT hide hint message`() = runTest(dispatcher) {
        // Prepare
        val account = accounts.create(AccountInput("Cash", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null))
        val tag = tags.create(TagInput("Trip", false))
        operations.create(OperationInput(LocalDate(2026, 11, 1), OperationDetails.Expense(account, 100, null, null), null, setOf(tag)))
        val viewModel = CategoriesViewModel(categories, operations, tags, CategorySegment.Tags)
        val expected = "Метку нельзя удалить: она стоит на операциях. Её можно скрыть."

        // Do
        viewModel.deleteTag(tag)
        advanceUntilIdle()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag created and hidden EXPECT it is listed as archived with its name`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoriesViewModel(categories, operations, tags, CategorySegment.Tags)
        backgroundScope.launch { viewModel.state.collect {} }
        viewModel.createTag(" Trip ")
        advanceUntilIdle()
        val id = viewModel.state.value.tags.single().id

        // Do
        viewModel.setTagArchived(id, true)
        advanceUntilIdle()
        val actual = viewModel.state.value.tags

        // Check
        assertEquals(listOf(TagEntry(id, "Trip", true, 0)), actual)
    }

    @Test
    fun `WHEN blank tag created EXPECT enter name message`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoriesViewModel(categories, operations, tags, CategorySegment.Tags)

        // Do
        viewModel.createTag("  ")
        advanceUntilIdle()
        val actual = viewModel.messages.first()

        // Check
        assertEquals("Введите название", actual)
    }

    @Test
    fun `WHEN incomes segment opened EXPECT only income categories are listed`() = runTest(dispatcher) {
        // Prepare
        categories.create(foodInput)
        categories.create(CategoryInput(null, "Salary", CategoryKind.INCOME, false, null, null))
        val viewModel = CategoriesViewModel(categories, operations, tags, CategorySegment.Incomes)
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value.groups.map { it.parent.name }

        // Check
        assertEquals(listOf("Salary"), actual)
    }

    @Test
    fun `WHEN save tapped twice EXPECT one category created and one close`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null)
        val closes = mutableListOf<Unit>()
        backgroundScope.launch { viewModel.state.collect {} }
        backgroundScope.launch { viewModel.closed.collect { closes.add(it) } }
        advanceUntilIdle()
        viewModel.setName("Snacks")

        // Do
        viewModel.save()
        viewModel.save()
        advanceUntilIdle()
        viewModel.save()
        advanceUntilIdle()
        val actual = categories.observeCategories().first().filter { !it.isSystem }.size to closes.size

        // Check
        assertEquals(1 to 1, actual)
    }

    @Test
    fun `WHEN category with an archived parent is saved EXPECT the parent is kept`() = runTest(dispatcher) {
        // Prepare
        val old = categories.create(CategoryInput(null, "Old", CategoryKind.EXPENSE, true, null, null))
        val child = categories.create(CategoryInput(old, "Child", CategoryKind.EXPENSE, false, null, null))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, child, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setName("Renamed")

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = categories.observeCategories().first().single { it.id == child }.let { it.name to it.parentId }

        // Check
        assertEquals("Renamed" to old, actual)
    }

    @Test
    fun `WHEN kind of a subcategory is changed to an incompatible one EXPECT the parent is dropped`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val cafe = categories.create(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, null))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, cafe, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        // Do
        viewModel.setKind(CategoryKind.INCOME)
        advanceUntilIdle()
        val actual = (viewModel.state.value as CategoryEditorState.Ready).form.parentId

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN category has an operation EXPECT it cannot be deleted`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val account = accounts.create(AccountInput("Cash", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null))
        operations.create(OperationInput(LocalDate(2026, 11, 1), OperationDetails.Expense(account, 100, food, null), null, emptySet()))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        val expected = false

        // Do
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canDelete

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category has a subcategory EXPECT it cannot be deleted`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        categories.create(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, null))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        val expected = false

        // Do
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canDelete

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category is empty EXPECT it can be deleted`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        val expected = true

        // Do
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canDelete

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new category is being created EXPECT it cannot be deleted`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        val expected = false

        // Do
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canDelete

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deletion is refused by the repository EXPECT it cannot be deleted any more`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, YearMonth(2026, 11), Money(1_000, CurrencyCode("AMD")))))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        val expected = false

        // Do
        viewModel.delete()
        advanceUntilIdle()
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canDelete

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category archived EXPECT it archived with the other fields kept`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, 3, "restaurant"))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()

        val expected = CategoryInput(null, "Food", CategoryKind.EXPENSE, true, 3, "restaurant")

        // Do
        viewModel.archive()
        advanceUntilIdle()
        val saved = categories.observeCategories(includeArchived = true).first().single { it.id == food }
        val actual = CategoryInput(saved.parentId, saved.name, saved.kind, saved.archived, saved.color, saved.icon)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category archived with an unsaved name in the form EXPECT the saved name kept`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setName("Renamed")

        val expected = "Food"

        // Do
        viewModel.archive()
        advanceUntilIdle()
        val actual = categories.observeCategories(includeArchived = true).first().single { it.id == food }.name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category archived EXPECT the screen closed`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        val closes = mutableListOf<Unit>()
        backgroundScope.launch { viewModel.closed.collect { closes.add(it) } }

        val expected = 1

        // Do
        viewModel.archive()
        advanceUntilIdle()
        val actual = closes.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category has a recurring operation EXPECT it cannot be deleted`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val account = accounts.create(AccountInput("Cash", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null))
        recurring.create(RecurringOperationInput(OperationDetails.Expense(account, 100, food, null), null, RecurrenceRule(LocalDate(2026, 11, 1), null, PeriodUnit.MONTH, 1)))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canDelete

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived category has an operation EXPECT delete not offered`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, true, null, null))
        val account = accounts.create(AccountInput("Cash", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null))
        operations.create(OperationInput(LocalDate(2026, 11, 1), OperationDetails.Expense(account, 100, food, null), null, emptySet()))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canOfferDelete

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived category is empty EXPECT delete offered`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, true, null, null))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = true

        // Do
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canOfferDelete

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN active category has an operation EXPECT delete offered`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val account = accounts.create(AccountInput("Cash", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null))
        operations.create(OperationInput(LocalDate(2026, 11, 1), OperationDetails.Expense(account, 100, food, null), null, emptySet()))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = true

        // Do
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canOfferDelete

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a new category is being created EXPECT delete not offered`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = false

        // Do
        val actual = (viewModel.state.value as CategoryEditorState.Ready).canOfferDelete

        // Check
        assertEquals(expected, actual)
    }
}
