package app.moneta.core.budget

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val cardInput = AccountInput(
    "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
    startBalanceMinor = 100_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)
private val novemberDay = LocalDate(2026, 11, 10)

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetMonthSharingTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(this@BudgetMonthSharingTest.dispatcher.scheduler)
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val settings = application.koin.get<SettingsRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val budget = application.koin.get<BudgetRepository>()
    private val rates = application.koin.get<ExchangeRateRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val currentDay = MutableStateFlow(novemberDay)
    private val planner = RecurringPlanner(application.koin.get(), { currentDay })
    private val service = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = budget,
        rates = rates,
        expectedRecurring = PlannerExpectedRecurring(planner, accounts),
        recurringPlanner = planner,
        today = { currentDay },
        computeDispatcher = dispatcher,
    )

    @AfterTest
    fun tearDown() {
        application.close()
    }

    @Test
    fun `WHEN operation amount edited while month observed EXPECT one new snapshot`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        recurring.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 12_000, food, null), null,
                RecurrenceRule(LocalDate(2026, 11, 18), null, PeriodUnit.MONTH, 1),
            ),
        )
        val id = operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 5_000, food, null), null, emptySet()),
        )
        val collected = mutableListOf<BudgetSnapshot>()
        backgroundScope.launch { service.observeMonth(november).toList(collected) }
        advanceUntilIdle()
        val before = collected.size

        // Do
        operations.update(
            id,
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 6_000, food, null), null, emptySet()),
        )
        advanceUntilIdle()

        // Check
        val expected = 1
        val actual = collected.size - before
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two collectors observe the same month EXPECT one snapshot for both`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        recurring.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 12_000, food, null), null,
                RecurrenceRule(LocalDate(2026, 11, 18), null, PeriodUnit.MONTH, 1),
            ),
        )
        val id = operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 5_000, food, null), null, emptySet()),
        )
        val first = mutableListOf<BudgetSnapshot>()
        val second = mutableListOf<BudgetSnapshot>()
        backgroundScope.launch { service.observeMonth(november).toList(first) }
        backgroundScope.launch { service.observeMonth(november).toList(second) }
        advanceUntilIdle()

        // Do
        operations.update(
            id,
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 6_000, food, null), null, emptySet()),
        )
        advanceUntilIdle()

        // Check
        val expected = first.last()
        val actual = second.last()
        assertSame(expected, actual)
    }

    @Test
    fun `WHEN operation added while month observed by two collectors EXPECT both see it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        recurring.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 12_000, food, null), null,
                RecurrenceRule(LocalDate(2026, 11, 18), null, PeriodUnit.MONTH, 1),
            ),
        )
        val id = operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 5_000, food, null), null, emptySet()),
        )
        val first = mutableListOf<BudgetSnapshot>()
        val second = mutableListOf<BudgetSnapshot>()
        backgroundScope.launch { service.observeMonth(november).toList(first) }
        backgroundScope.launch { service.observeMonth(november).toList(second) }
        advanceUntilIdle()

        // Do
        operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 2_000, food, null), null, emptySet()),
        )
        advanceUntilIdle()

        // Check
        val expected = Money(-7_000, AMD)
        val actual = ((first.last() as BudgetSnapshot.Ready).month as BudgetMonth.Active).envelopes.first { it.categoryId == food }.activity.total to
            ((second.last() as BudgetSnapshot.Ready).month as BudgetMonth.Active).envelopes.first { it.categoryId == food }.activity.total
        assertEquals(expected to expected, actual)
    }

    @Test
    fun `WHEN month observed again after collectors left EXPECT snapshot with the new operation`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        recurring.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 12_000, food, null), null,
                RecurrenceRule(LocalDate(2026, 11, 18), null, PeriodUnit.MONTH, 1),
            ),
        )
        val id = operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 5_000, food, null), null, emptySet()),
        )
        val collector = backgroundScope.launch { service.observeMonth(november).toList(mutableListOf()) }
        advanceUntilIdle()
        collector.cancel()
        advanceUntilIdle()

        // Do
        operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 2_000, food, null), null, emptySet()),
        )

        // Check
        val expected = Money(-7_000, AMD)
        val snapshot = service.observeMonth(november).first() as BudgetSnapshot.Ready
        val actual = (snapshot.month as BudgetMonth.Active).envelopes.first { it.categoryId == food }.activity.total
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation edited while month with its past observed EXPECT one new snapshot`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val collected = mutableListOf<BudgetSnapshot>()
        backgroundScope.launch { service.observeMonth(november).toList(collected) }
        advanceUntilIdle()
        val before = collected.size

        // Do
        service.edit(november) { mapOf(food to Money(1_000, AMD)) }
        advanceUntilIdle()

        // Check
        val expected = 1 to 3
        val actual = collected.size - before to (collected.last() as BudgetSnapshot.Ready).previous.size
        assertEquals(expected, actual)
    }
}
