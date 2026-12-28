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
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.money.Money
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagInput
import app.moneta.feature.categories.logic.CategorySegment
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val categories = application.koin.get<CategoryRepository>()
    private val tags = application.koin.get<TagRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val budget = application.koin.get<BudgetRepository>()

    /** Whether the category was already archived at each `releaseToFree` call. */
    private val archivedAtRelease = mutableListOf<Boolean>()
    private var releaseFails = false
    private val release = object : EnvelopeRelease {
        override suspend fun releaseToFree(categoryId: CategoryId) {
            if (releaseFails) throw DomainException.Conflict("release failed")
            archivedAtRelease += categories.observeCategory(categoryId).first()?.archived ?: false
        }
    }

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

    @Test
    fun `WHEN category archived by the switch and saved EXPECT envelope released once before the update`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null, release)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setArchived(true)
        val expected = listOf(false)

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = archivedAtRelease.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category archived by the archive action EXPECT envelope released once before the update`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null, release)
        val expected = listOf(false)

        // Do
        viewModel.archive()
        advanceUntilIdle()
        val actual = archivedAtRelease.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category unarchived or saved without the flag changed EXPECT envelope not released`() = runTest(dispatcher) {
        // Prepare
        val old = categories.create(CategoryInput(null, "Old", CategoryKind.EXPENSE, true, null, null))
        val food = categories.create(foodInput)
        val unarchive = CategoryEditorViewModel(categories, operations, recurring, old, null, null, release)
        val rename = CategoryEditorViewModel(categories, operations, recurring, food, null, null, release)
        backgroundScope.launch { unarchive.state.collect {} }
        backgroundScope.launch { rename.state.collect {} }
        advanceUntilIdle()
        unarchive.setArchived(false)
        rename.setName("Groceries")

        val expected = emptyList<Boolean>()

        // Do
        unarchive.save()
        rename.save()
        advanceUntilIdle()
        val actual = archivedAtRelease.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN release fails on archiving EXPECT category not archived and failure message`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        releaseFails = true
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null, release)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setArchived(true)
        val expected = false to "Не удалось вернуть остаток в Свободные"

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = categories.observeCategory(food).first()!!.archived to viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category has recurring operations EXPECT their count in the state`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val transport = categories.create(transportInput)
        val account = accounts.create(AccountInput("Cash", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null))
        val rule = RecurrenceRule(LocalDate(2026, 11, 1), null, PeriodUnit.MONTH, 1)
        recurring.create(RecurringOperationInput(OperationDetails.Expense(account, 100, food, null), null, rule))
        recurring.create(RecurringOperationInput(OperationDetails.Expense(account, 200, food, null), null, rule))
        recurring.create(RecurringOperationInput(OperationDetails.Expense(account, 300, transport, null), null, rule))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        backgroundScope.launch { viewModel.state.collect {} }

        val expected = 2

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as CategoryEditorState.Ready).recurringCount

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN already archived category renamed and saved EXPECT envelope not released`() = runTest(dispatcher) {
        // Prepare
        val old = categories.create(CategoryInput(null, "Old", CategoryKind.EXPENSE, true, null, null))
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, old, null, null, release)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        viewModel.setName("Older")
        val expected = emptyList<Boolean>()

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = archivedAtRelease.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN release fails on the archive action EXPECT category not archived and failure message`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        releaseFails = true
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null, release)
        val expected = false to "Не удалось вернуть остаток в Свободные"

        // Do
        viewModel.archive()
        advanceUntilIdle()
        val actual = categories.observeCategory(food).first()!!.archived to viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opened form is edited and reverted EXPECT dirty only while it differs`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        advanceUntilIdle()
        val expected = listOf(false, true, false)

        // Do
        val actual = mutableListOf(viewModel.dirty.value)
        viewModel.setName("Meals")
        advanceUntilIdle()
        actual += viewModel.dirty.value
        viewModel.setName("Food")
        advanceUntilIdle()
        actual += viewModel.dirty.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new category is submitted EXPECT saved answer with its id and a clean form`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null)
        advanceUntilIdle()
        viewModel.setName(" Snacks ")
        val answers = mutableListOf<CategoryOutcome>()

        // Do
        viewModel.submit { answers += it }
        advanceUntilIdle()
        val id = categories.observeCategories().first().single { !it.isSystem }.id
        val actual = answers to viewModel.dirty.value

        // Check
        assertEquals(listOf<CategoryOutcome>(CategoryOutcome.Saved(id)) to false, actual)
    }

    @Test
    fun `WHEN new category is submitted again EXPECT the same category updated`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null)
        advanceUntilIdle()
        viewModel.setName("Snacks")
        viewModel.submit {}
        advanceUntilIdle()
        viewModel.setName("Sweets")
        val expected = listOf("Sweets")

        // Do
        viewModel.submit {}
        advanceUntilIdle()
        val actual = categories.observeCategories().first().filter { !it.isSystem }.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blank name is submitted EXPECT invalid name field`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null)
        advanceUntilIdle()
        val answers = mutableListOf<CategoryOutcome>()
        val expected = listOf<CategoryOutcome>(CategoryOutcome.Invalid("name", "Введите название"))

        // Do
        viewModel.submit { answers += it }
        advanceUntilIdle()
        val actual = answers.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category is submitted as its own subcategory EXPECT invalid parent field`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        advanceUntilIdle()
        viewModel.setParent(food)
        val answers = mutableListOf<CategoryOutcome>()
        val expected = listOf<CategoryOutcome>(CategoryOutcome.Invalid("parent", "Категория не может быть подкатегорией самой себя"))

        // Do
        viewModel.submit { answers += it }
        advanceUntilIdle()
        val actual = answers.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN release fails on a submit EXPECT failed answer and no message`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        releaseFails = true
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null, release)
        val messages = mutableListOf<String>()
        backgroundScope.launch { viewModel.messages.collect { messages += it } }
        advanceUntilIdle()
        viewModel.setArchived(true)
        val answers = mutableListOf<CategoryOutcome>()
        val expected = listOf<CategoryOutcome>(CategoryOutcome.Failed("Не удалось вернуть остаток в Свободные")) to emptyList<String>()

        // Do
        viewModel.submit { answers += it }
        advanceUntilIdle()
        val actual = answers.toList() to messages.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blank tag is submitted EXPECT invalid name field`() = runTest(dispatcher) {
        // Prepare
        val viewModel = TagEditorViewModel(tags, null, edits())
        viewModel.setName("  ")
        val answers = mutableListOf<TagOutcome>()
        val expected = listOf<TagOutcome>(TagOutcome.Invalid("name", "Введите название"))

        // Do
        viewModel.submit { answers += it }
        advanceUntilIdle()
        val actual = answers.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new tag is submitted twice EXPECT one tag with the last name and a clean form`() = runTest(dispatcher) {
        // Prepare
        val viewModel = TagEditorViewModel(tags, null, edits())
        viewModel.setName("Trip")
        viewModel.submit {}
        advanceUntilIdle()
        viewModel.setName("Travel ")
        val expected = listOf("Travel") to false

        // Do
        viewModel.submit {}
        advanceUntilIdle()
        val actual = tags.observeTags(includeArchived = true).first().map { it.name } to viewModel.dirty.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag hidden while its form is open is renamed EXPECT it stays hidden`() = runTest(dispatcher) {
        // Prepare
        val trip = tags.create(TagInput("Trip", archived = false))
        val viewModel = TagEditorViewModel(tags, trip, edits())
        advanceUntilIdle()
        viewModel.setName("Travel")
        tags.update(trip, TagInput("Trip", archived = true))
        val expected = listOf("Travel" to true)

        // Do
        viewModel.submit {}
        advanceUntilIdle()
        val actual = tags.observeTags(includeArchived = true).first().map { it.name to it.archived }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN family changes another field while the form is open EXPECT submit keeps it`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null)
        advanceUntilIdle()
        viewModel.setName("Meals")
        categories.update(food, foodInput.copy(kind = CategoryKind.BOTH, color = 5, icon = "pets"))
        val expected = foodInput.copy(name = "Meals", kind = CategoryKind.BOTH, color = 5, icon = "pets")

        // Do
        viewModel.submit {}
        advanceUntilIdle()
        val actual = categories.observeCategory(food).first()?.toInput()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN submitted again while the first write runs EXPECT both answered and one category`() = runTest(dispatcher) {
        // Prepare
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null)
        advanceUntilIdle()
        viewModel.setName("Snacks")
        val answers = mutableListOf<CategoryOutcome>()

        // Do
        viewModel.submit { answers += it }
        viewModel.submit { answers += it }
        advanceUntilIdle()
        val id = categories.observeCategories().first().single { !it.isSystem }.id
        val actual = answers.toList()

        // Check
        assertEquals(listOf<CategoryOutcome>(CategoryOutcome.Saved(id), CategoryOutcome.Saved(id)), actual)
    }

    @Test
    fun `WHEN submitted and taken back EXPECT the previous name`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        val history = UndoHistory()
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, food, null, null, edits = edits(history))
        advanceUntilIdle()
        viewModel.setName("Meals")
        viewModel.submit {}
        advanceUntilIdle()

        // Do
        history.undoLast()
        advanceUntilIdle()
        val actual = categories.observeCategory(food).first()?.name

        // Check
        assertEquals("Food", actual)
    }

    @Test
    fun `WHEN the phone form is saved EXPECT nothing recorded for undo`() = runTest(dispatcher) {
        // Prepare
        val history = UndoHistory()
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, null, null, null, edits = edits(history))
        advanceUntilIdle()
        viewModel.setName("Snacks")

        // Do
        viewModel.save()
        advanceUntilIdle()
        val actual = history.notice.value

        // Check
        assertEquals(null, actual)
    }

    private fun edits(history: UndoHistory = UndoHistory()) =
        DirectoryEdits(categories, tags, application.koin.get<PayeeRepository>(), history)

    /** Deleted by another device; only the money of its envelope keeps it, and archiving takes that away. */
    private suspend fun keptByMoney(): Pair<CategoryId, EnvelopeRelease> {
        val month = YearMonth(2026, 12)
        val amd = CurrencyCode("AMD")
        val id = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(id, month, Money(6_000, amd))))
        application.koin.get<MonetaDatabase>().categoryQueries.softDelete(1, 1, id.value.toString())
        return id to object : EnvelopeRelease {
            override suspend fun releaseToFree(categoryId: CategoryId) = budget.setAllocations(listOf(AllocationChange(id, month, Money(0, amd))))
        }
    }

    @Test
    fun `WHEN category kept only by its money is archived in the editor EXPECT the screen closed without an error`() = runTest(dispatcher) {
        // Prepare
        val (id, emptied) = keptByMoney()
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, id, null, null, emptied)
        val closes = mutableListOf<Unit>()
        val told = mutableListOf<String>()
        backgroundScope.launch { viewModel.closed.collect { closes.add(it) } }
        backgroundScope.launch { viewModel.messages.collect { told.add(it) } }
        val expected = 1 to emptyList<String>()

        // Do
        viewModel.archive()
        advanceUntilIdle()
        runCurrent()
        val actual = closes.size to told.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category kept only by its money is archived by the switch and saved EXPECT the screen closed without an error`() = runTest(dispatcher) {
        // Prepare
        val (id, emptied) = keptByMoney()
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, id, null, null, emptied)
        val closes = mutableListOf<Unit>()
        val told = mutableListOf<String>()
        backgroundScope.launch { viewModel.state.collect {} }
        backgroundScope.launch { viewModel.closed.collect { closes.add(it) } }
        backgroundScope.launch { viewModel.messages.collect { told.add(it) } }
        advanceUntilIdle()
        val expected = 1 to emptyList<String>()

        // Do
        viewModel.setArchived(true)
        viewModel.save()
        advanceUntilIdle()
        runCurrent()
        val actual = closes.size to told.toList()

        // Check
        assertEquals(expected, actual)
    }

    private fun savedAfterDeletion(change: CategoryEditorViewModel.() -> Unit) = runTest(dispatcher) {
        // Prepare
        val id = categories.create(foodInput)
        val viewModel = CategoryEditorViewModel(categories, operations, recurring, id, null, null, release)
        val closes = mutableListOf<Unit>()
        val told = mutableListOf<String>()
        backgroundScope.launch { viewModel.state.collect {} }
        backgroundScope.launch { viewModel.closed.collect { closes.add(it) } }
        backgroundScope.launch { viewModel.messages.collect { told.add(it) } }
        advanceUntilIdle()
        viewModel.change()
        categories.delete(id)
        advanceUntilIdle()
        val expected = 0 to listOf("Категория уже удалена")

        // Do
        viewModel.save()
        advanceUntilIdle()
        runCurrent()
        val actual = closes.size to told.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category was deleted while its name was edited EXPECT it said and the form open`() = savedAfterDeletion { setName("Food and drinks") }

    @Test
    fun `WHEN category was deleted before it was archived with a new name EXPECT it said and the form open`() = savedAfterDeletion {
        setName("Food and drinks")
        setArchived(true)
    }

    @Test
    fun `WHEN category kept only by its money is archived in the wide section EXPECT done`() = runTest(dispatcher) {
        // Prepare
        val (id, emptied) = keptByMoney()
        val edits = DirectoryEdits(categories, tags, application.koin.get<PayeeRepository>(), UndoHistory(), emptied)
        val expected = true to null

        // Do
        val done = edits.archiveCategory(id)
        val actual = done to categories.observeCategory(id).first()

        // Check
        assertEquals(expected, actual)
    }
}
