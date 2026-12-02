package app.moneytracker.feature.operations.picker

import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.designsystem.mapping.CategoryVisual
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.PayeeRepository
import app.moneytracker.core.model.repository.TagRepository
import app.moneytracker.core.model.tag.TagId
import app.moneytracker.core.model.tag.TagInput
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
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock

private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val transportInput = CategoryInput(null, "Transport", CategoryKind.EXPENSE, false, null, null)

@OptIn(ExperimentalCoroutinesApi::class)
class PickerViewModelsTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@PickerViewModelsTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val categories = application.koin.get<CategoryRepository>()
    private val payees = application.koin.get<PayeeRepository>()
    private val tags = application.koin.get<TagRepository>()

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
    fun `WHEN query typed in category picker EXPECT list narrows to matching categories`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        categories.create(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, null))
        categories.create(transportInput)
        val viewModel = CategoryAllViewModel(categories, CategoryPickMode.Expense)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf("Food")

        // Do
        viewModel.setQuery("caf")
        advanceUntilIdle()
        val actual = viewModel.state.value.nodes.map { it.parent.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category is archived EXPECT it is not shown in category picker`() = runTest(dispatcher) {
        // Prepare
        categories.create(foodInput)
        categories.create(transportInput.copy(archived = true))
        val viewModel = CategoryAllViewModel(categories, CategoryPickMode.Expense)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf("Food")

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value.nodes.map { it.parent.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory has an archived parent EXPECT it is shown at top level with parent icon and color`() = runTest(dispatcher) {
        // Prepare
        val parent = categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, true, 1, "restaurant"))
        val child = categories.create(CategoryInput(parent, "Cafe", CategoryKind.EXPENSE, false, 2, null))
        val viewModel = CategoryAllViewModel(categories, CategoryPickMode.Expense)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = CategoryVisual("restaurant", CategoryColor.Blue)

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value.nodes.single().visuals.getValue(child)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income picker opened EXPECT expense only categories are not in the income list`() = runTest(dispatcher) {
        // Prepare
        categories.create(foodInput)
        val salary = CategoryInput(null, "Salary", CategoryKind.INCOME, false, null, null)
        categories.create(salary)
        val viewModel = CategoryAllViewModel(categories, CategoryPickMode.Income)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf("Salary")

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value.nodes.map { it.parent.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income picker opened EXPECT expense categories are offered as refund and searchable`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        categories.create(CategoryInput(food, "Cafe", CategoryKind.EXPENSE, false, null, null))
        categories.create(CategoryInput(null, "Salary", CategoryKind.INCOME, false, null, null))
        val viewModel = CategoryAllViewModel(categories, CategoryPickMode.Income)
        backgroundScope.launch { viewModel.state.collect {} }
        viewModel.setQuery("caf")
        advanceUntilIdle()
        val expected = listOf(food to "Food")

        // Do
        val actual = viewModel.state.value.refundNodes.map { it.parent.id to it.parent.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense picker opened EXPECT no refund group`() = runTest(dispatcher) {
        // Prepare
        categories.create(foodInput)
        categories.create(CategoryInput(null, "Salary", CategoryKind.INCOME, false, null, null))
        val viewModel = CategoryAllViewModel(categories, CategoryPickMode.Expense)
        backgroundScope.launch { viewModel.state.collect {} }

        // Do
        advanceUntilIdle()
        val actual = viewModel.state.value.refundNodes

        // Check
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN new payee created EXPECT pick with its id and no category`() = runTest(dispatcher) {
        // Prepare
        val viewModel = PayeePickerViewModel(payees, application.koin.get(), categories, application.koin.get<Clock>(), OperationKind.EXPENSE)

        // Do
        val pick = viewModel.create("  Pizza ")
        val expected = PayeePick(payees.findByName("Pizza")!!, "Pizza", null)

        // Check
        assertEquals(expected, pick)
    }

    @Test
    fun `WHEN payee with the same name exists in other case EXPECT existing payee returned and no duplicate`() = runTest(dispatcher) {
        // Prepare
        val existing = payees.create("Pizza")
        val viewModel = PayeePickerViewModel(payees, application.koin.get(), categories, application.koin.get<Clock>(), OperationKind.EXPENSE)
        val expected = listOf(existing)

        // Do
        viewModel.create("pizza")
        val actual = payees.observePayees().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blank payee name created EXPECT message and nothing returned`() = runTest(dispatcher) {
        // Prepare
        val viewModel = PayeePickerViewModel(payees, application.koin.get(), categories, application.koin.get<Clock>(), OperationKind.EXPENSE)

        // Do
        val pick = viewModel.create("   ")
        val actual = viewModel.messages.first()

        // Check
        assertNull(pick)
        assertEquals("Введите название", actual)
    }

    @Test
    fun `WHEN tag created in picker EXPECT it is chosen`() = runTest(dispatcher) {
        // Prepare
        val viewModel = TagPickerViewModel(tags, application.koin.get(), emptySet())

        // Do
        viewModel.create("Trip")
        val expected = setOf(tags.findByName("Trip")!!)
        val actual = viewModel.result()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag creation is submitted EXPECT chosen set with the new tag is passed out without any UI scope`() = runTest(dispatcher) {
        // Prepare
        val viewModel = TagPickerViewModel(tags, application.koin.get(), emptySet())
        val passedOut = mutableListOf<Set<TagId>>()
        viewModel.onChange = { passedOut += it }

        // Do
        viewModel.submitCreate("Trip")
        advanceUntilIdle()
        val expected = listOf(setOf(tags.findByName("Trip")!!))
        val actual = passedOut.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag with the same name exists EXPECT existing tag is chosen and not duplicated`() = runTest(dispatcher) {
        // Prepare
        val existing = tags.create(TagInput("Trip", false))
        val viewModel = TagPickerViewModel(tags, application.koin.get(), emptySet())
        val expected = listOf(existing)

        // Do
        viewModel.create("trip")
        val actual = tags.observeTags().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN chosen tag toggled EXPECT it is removed from result`() = runTest(dispatcher) {
        // Prepare
        val trip = tags.create(TagInput("Trip", false))
        val work = tags.create(TagInput("Work", false))
        val viewModel = TagPickerViewModel(tags, application.koin.get(), setOf(trip, work))
        val expected = setOf(work)

        // Do
        viewModel.toggle(trip)
        val actual = viewModel.result()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN create tapped twice while the first is running EXPECT one payee created`() = runTest(dispatcher) {
        // Prepare
        val viewModel = PayeePickerViewModel(payees, application.koin.get(), categories, application.koin.get<Clock>(), OperationKind.EXPENSE)
        val first = async { viewModel.create("Pizza") }
        val second = async { viewModel.create("Pizza") }

        // Do
        awaitAll(first, second)
        val actual = payees.observePayees().first().map { it.name }

        // Check
        assertEquals(listOf("Pizza"), actual)
    }

    @Test
    fun `WHEN create tapped twice while the first is running EXPECT one tag created`() = runTest(dispatcher) {
        // Prepare
        val viewModel = TagPickerViewModel(tags, application.koin.get(), emptySet())
        val first = async { viewModel.create("Trip") }
        val second = async { viewModel.create("Trip") }

        // Do
        awaitAll(first, second)
        val actual = tags.observeTags().first().map { it.name }

        // Check
        assertEquals(listOf("Trip"), actual)
    }
}
