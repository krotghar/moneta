package app.moneytracker.core.budget

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.category.CategoryInput
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val usdCardInput = AccountInput(
    "USD card", AccountType.CARD, USD, inBudget = true, archived = false,
    startBalanceMinor = 0, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)
private val amdToUsdRate = ExchangeRateInput(LocalDate(2026, 10, 1), AMD, USD, FixedDecimal.parse("0.0025"), RateSource.CBA)
private val cardInput = AccountInput(
    "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
    startBalanceMinor = 100_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)

class BudgetServiceTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        // A separate dispatcher on the same scheduler makes every database call a real suspension point.
        override val dispatcher: CoroutineDispatcher = StandardTestDispatcher(this@BudgetServiceTest.dispatcher.scheduler)
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val settings = application.koin.get<SettingsRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val budget = application.koin.get<BudgetRepository>()
    private val rates = application.koin.get<ExchangeRateRepository>()
    private val currentDay = MutableStateFlow(LocalDate(2026, 12, 31))
    private val service = BudgetService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = budget,
        rates = rates,
        expectedRecurring = NoExpectedRecurring,
        today = { currentDay },
        computeDispatcher = dispatcher,
    )

    @AfterTest
    fun tearDown() {
        application.close()
    }

    @Test
    fun `WHEN allocated amount typed EXPECT it replaces the allocation`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(10_000, AMD))))
        val expected = listOf(Money(3_000, AMD))

        // Do
        service.setAllocated(food, november, Money(3_000, AMD))
        val actual = budget.observeAllocations(november, november).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocating to month before budget start EXPECT invalid input`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)

        // Do
        val action = suspend { service.setAllocated(food, september, Money(5_000, AMD)) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }

    @Test
    fun `WHEN allocating in other than main currency EXPECT invalid input`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)

        // Do
        val action = suspend { service.setAllocated(food, november, Money(5_000, USD)) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }

    @Test
    fun `WHEN budget settings missing EXPECT not configured`() = runTest(dispatcher) {
        // Prepare
        val expected = BudgetSnapshot.NotConfigured(missingMainCurrency = true, missingStartMonth = true)

        // Do
        val actual = service.observeMonth(november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget observed from database EXPECT free money of stored operations and allocations`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        operations.create(
            OperationInput(LocalDate(2026, 10, 5), OperationDetails.Income(card, 300_000, null, null), null, emptySet()),
        )
        budget.setAllocations(listOf(AllocationChange(food, october, Money(50_000, AMD))))
        val expected = Money(350_000, AMD)

        // Do
        val snapshot = service.observeMonth(october).first() as BudgetSnapshot.Ready
        val actual = (snapshot.month as BudgetMonth.Active).free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date of a planned income comes EXPECT free money is recounted with it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        operations.create(
            OperationInput(LocalDate(2026, 12, 25), OperationDetails.Income(card, 300_000, null, null), null, emptySet()),
        )
        currentDay.value = LocalDate(2026, 12, 1)
        val expected = listOf(Money(100_000, AMD), Money(400_000, AMD))
        val freeMoney = async {
            service.observeMonth(december)
                .map { ((it as BudgetSnapshot.Ready).month as BudgetMonth.Active).free.total }
                .take(2)
                .toList()
        }
        advanceUntilIdle()

        // Do
        currentDay.value = LocalDate(2026, 12, 25)
        val actual = freeMoney.await()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense in other currency stored with rate EXPECT envelope shows it in main currency`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val usdCard = accounts.create(usdCardInput)
        rates.upsert(amdToUsdRate)
        operations.create(
            OperationInput(LocalDate(2026, 10, 15), OperationDetails.Expense(usdCard, 1_000, food, null), null, emptySet()),
        )
        val expected = Money(-400_000, AMD)

        // Do
        val snapshot = service.observeMonth(october).first() as BudgetSnapshot.Ready
        val actual = (snapshot.month as BudgetMonth.Active).envelopes.first { it.categoryId == food }.activity.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a future income is created EXPECT the month of the budget is unchanged`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        currentDay.value = LocalDate(2026, 11, 20)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Income(card, 300_000, null, null), null, emptySet()),
        )
        budget.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD))))
        val expected = (service.observeMonth(november).first() as BudgetSnapshot.Ready).month

        // Do
        operations.create(
            OperationInput(LocalDate(2026, 11, 25), OperationDetails.Income(card, 250_000, null, null), null, emptySet()),
        )
        val actual = (service.observeMonth(november).first() as BudgetSnapshot.Ready).month

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a future income is created EXPECT it is in the expected income`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        currentDay.value = LocalDate(2026, 11, 20)
        val card = accounts.create(cardInput)
        val future = operations.create(
            OperationInput(LocalDate(2026, 11, 25), OperationDetails.Income(card, 250_000, null, null), null, emptySet()),
        )
        val expected = listOf(future)

        // Do
        val snapshot = service.observeMonth(november).first() as BudgetSnapshot.Ready
        val actual = snapshot.expectedIncome.items.map { it.operation.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the day of an expected income comes EXPECT it moves from the expected income to free money`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        currentDay.value = LocalDate(2026, 11, 20)
        val card = accounts.create(cardInput)
        operations.create(
            OperationInput(LocalDate(2026, 11, 25), OperationDetails.Income(card, 250_000, null, null), null, emptySet()),
        )
        val expected = ExpectedIncome.NONE to Money(250_000, AMD)
        val snapshots = async {
            service.observeMonth(november)
                .map { it as BudgetSnapshot.Ready }
                .take(2)
                .toList()
        }
        advanceUntilIdle()

        // Do
        currentDay.value = LocalDate(2026, 11, 25)
        val (before, after) = snapshots.await()
        val actual = after.expectedIncome to (after.month as BudgetMonth.Active).free.total - (before.month as BudgetMonth.Active).free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a future income is deleted EXPECT it is not in the expected income`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        currentDay.value = LocalDate(2026, 11, 20)
        val card = accounts.create(cardInput)
        val future = operations.create(
            OperationInput(LocalDate(2026, 11, 25), OperationDetails.Income(card, 250_000, null, null), null, emptySet()),
        )
        operations.delete(future)
        val expected = ExpectedIncome.NONE

        // Do
        val actual = (service.observeMonth(november).first() as BudgetSnapshot.Ready).expectedIncome

        // Check
        assertEquals(expected, actual)
    }
}
