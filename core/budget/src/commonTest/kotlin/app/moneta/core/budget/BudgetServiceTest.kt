package app.moneta.core.budget

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.database.newTestDriver
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import app.moneta.core.model.category.CategoryId
import org.koin.dsl.koinApplication
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val september = YearMonth(2026, 9)
private val october = YearMonth(2026, 10)
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val january = YearMonth(2027, 1)
private val february = YearMonth(2027, 2)
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val cafeInput = CategoryInput(null, "Cafe", CategoryKind.EXPENSE, false, null, null)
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
        override fun createDriver(): SqlDriver = newTestDriver()
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val settings = application.koin.get<SettingsRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val budget = application.koin.get<BudgetRepository>()
    private val rates = application.koin.get<ExchangeRateRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val currentDay = MutableStateFlow(LocalDate(2026, 12, 31))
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
    fun `WHEN money moved between envelopes EXPECT source allocation lowered and receiver raised`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(10_000, AMD)), AllocationChange(cafe, november, Money(1_000, AMD))))
        val expected = mapOf(food to 6_000L, cafe to 5_000L)

        // Do
        service.move(food, cafe, november, Money(4_000, AMD))
        val actual = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moved from free money EXPECT only receiver allocation raised`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(2_000, AMD))))
        val expected = mapOf(food to 5_000L)

        // Do
        service.move(null, food, november, Money(3_000, AMD))
        val actual = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moved to free money EXPECT only source allocation lowered`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val expected = mapOf(food to 7_000L)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(10_000, AMD))))

        // Do
        service.move(food, null, november, Money(3_000, AMD))
        val actual = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more moved than the source has EXPECT source allocation goes negative`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        val expected = mapOf(food to -4_000L, cafe to 4_000L)

        // Do
        service.move(food, cafe, november, Money(4_000, AMD))
        val actual = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moved EXPECT free money unchanged and envelopes follow`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        accounts.create(cardInput)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(10_000, AMD))))
        val before = (service.observeMonth(december).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val expected = listOf(before.free.total.amountMinor, 6_000L, 4_000L)

        // Do
        service.move(food, cafe, december, Money(4_000, AMD))
        val after = (service.observeMonth(december).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val actual = listOf(
            after.free.total.amountMinor,
            after.envelopes.first { it.categoryId == food }.available.total.amountMinor,
            after.envelopes.first { it.categoryId == cafe }.available.total.amountMinor,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moved to the same envelope EXPECT invalid input`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)

        // Do
        val action = suspend { service.move(food, food, november, Money(1_000, AMD)) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }

    @Test
    fun `WHEN money moved from free money to free money EXPECT invalid input`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)

        // Do
        val action = suspend { service.move(null, null, november, Money(1_000, AMD)) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }

    @Test
    fun `WHEN zero amount moved EXPECT invalid input`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)

        // Do
        val action = suspend { service.move(food, cafe, november, Money(0, AMD)) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }

    @Test
    fun `WHEN money moved in month before budget start EXPECT invalid input`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)

        // Do
        val action = suspend { service.move(food, cafe, september, Money(1_000, AMD)) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }

    @Test
    fun `WHEN money moved in other than main currency EXPECT invalid input`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)

        // Do
        val action = suspend { service.move(food, cafe, november, Money(1_000, USD)) }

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
        val actual = snapshot.expectedIncome.items.mapNotNull { it.operation?.id }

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

    @Test
    fun `WHEN recurring rules exist EXPECT the month of the budget is unchanged`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        currentDay.value = LocalDate(2026, 11, 20)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(50_000, AMD))))
        val before = (service.observeMonth(november).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        // The rules are really expected in the envelope, and still nothing else changes.
        val expected = Triple(before.free, before.envelopes.map { it.copy(expected = Figure.of(AMD, emptyList())) }, true)

        // Do
        recurring.create(
            RecurringOperationInput(
                OperationDetails.Expense(card, 12_000, food, null), null,
                RecurrenceRule(LocalDate(2026, 11, 18), null, PeriodUnit.MONTH, 1),
            ),
        )
        recurring.create(
            RecurringOperationInput(
                OperationDetails.Income(card, 250_000, null, null), null,
                RecurrenceRule(LocalDate(2026, 11, 25), null, PeriodUnit.MONTH, 1),
            ),
        )
        val month = (service.observeMonth(november).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val actual = Triple(
            month.free,
            month.envelopes.map { it.copy(expected = Figure.of(AMD, emptyList())) },
            month.envelopes.any { it.expected.lines.isNotEmpty() },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an income rule is posted on its date EXPECT free money grows by the expected total`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        currentDay.value = LocalDate(2026, 11, 20)
        val card = accounts.create(cardInput)
        val details = OperationDetails.Income(card, 250_000, null, null)
        val rule = recurring.create(
            RecurringOperationInput(details, null, RecurrenceRule(LocalDate(2026, 11, 25), null, PeriodUnit.MONTH, 1)),
        )
        val before = service.observeMonth(november).first() as BudgetSnapshot.Ready
        val expected = before.expectedIncome.total

        // Do
        currentDay.value = LocalDate(2026, 11, 25)
        recurring.post(rule, LocalDate(2026, 11, 25), OperationInput(LocalDate(2026, 11, 25), details, null, emptySet()))
        val after = service.observeMonth(november).first() as BudgetSnapshot.Ready
        val actual = (after.month as BudgetMonth.Active).free.total - (before.month as BudgetMonth.Active).free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an income rule is overdue EXPECT it is expected as due and leaves when posted`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        currentDay.value = LocalDate(2026, 11, 20)
        val card = accounts.create(cardInput)
        val details = OperationDetails.Income(card, 250_000, null, null)
        val rule = recurring.create(
            RecurringOperationInput(details, null, RecurrenceRule(LocalDate(2026, 11, 18), null, PeriodUnit.MONTH, 1)),
        )
        val expected = listOf(true) to ExpectedIncome.NONE

        // Do
        val overdue = (service.observeMonth(november).first() as BudgetSnapshot.Ready).expectedIncome.items.map { it.due }
        recurring.post(rule, LocalDate(2026, 11, 18), OperationInput(LocalDate(2026, 11, 20), details, null, emptySet()))
        val posted = (service.observeMonth(november).first() as BudgetSnapshot.Ready).expectedIncome
        val actual = overdue to posted

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope with carryover released EXPECT its available is zero and free money grows by it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, october, Money(50_000, AMD)), AllocationChange(food, december, Money(10_000, AMD))))
        val before = service.observeMonth(december).first() as BudgetSnapshot.Ready
        val freeBefore = (before.month as BudgetMonth.Active).free.total.amountMinor
        val expected = listOf(0L, freeBefore + 60_000)

        // Do
        service.releaseToFree(food)
        val after = (service.observeMonth(december).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val actual = listOf(after.envelopes.first { it.categoryId == food }.available.total.amountMinor, after.free.total.amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope released EXPECT later allocations zeroed and earlier ones kept`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(
            listOf(
                AllocationChange(food, october, Money(5_000, AMD)),
                AllocationChange(food, november, Money(7_000, AMD)),
                AllocationChange(food, january, Money(3_000, AMD)),
                AllocationChange(food, february, Money(4_000, AMD)),
            ),
        )
        val expected = listOf(october to 5_000L, november to 7_000L, january to 0L, february to 0L)

        // Do
        service.releaseToFree(food)
        val actual = budget.observeAllocations(october, february).first()
            .filter { it.month != december }
            .map { it.month to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN overspent envelope released EXPECT allocations untouched`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(1_000, AMD))))
        operations.create(OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 5_000, food, null), null, emptySet()))
        val expected = listOf(december to 1_000L)

        // Do
        service.releaseToFree(food)
        val actual = budget.observeAllocations(october, february).first().map { it.month to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is not configured and envelope released EXPECT allocations untouched`() = runTest(dispatcher) {
        // Prepare
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(10_000, AMD))))
        val expected = listOf(december to 10_000L)

        // Do
        service.releaseToFree(food)
        val actual = budget.observeAllocations(october, february).first().map { it.month to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN today is before the budget start and envelope released EXPECT start month allocation lowered`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, october, Money(20_000, AMD))))
        currentDay.value = LocalDate(2026, 8, 15)
        val expected = listOf(october to 0L)

        // Do
        service.releaseToFree(food)
        val actual = budget.observeAllocations(october, february).first().map { it.month to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope without money and later allocations released EXPECT no allocation records`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val expected = emptyList<Pair<YearMonth, Long>>()

        // Do
        service.releaseToFree(food)
        val actual = budget.observeAllocations(october, february).first().map { it.month to it.amount.amountMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope released EXPECT the allocation change is logged for sync like a typed one`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(10_000, AMD))))
        val database = application.koin.get<MonetaDatabase>()
        val seen = database.changeLogQueries.selectAll().executeAsList().size
        val expected = listOf("BUDGET_ALLOCATION" to "UPDATE")

        // Do
        service.releaseToFree(food)
        val actual = database.changeLogQueries.selectAll().executeAsList().drop(seen).map { it.entity_type to it.change_type }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only uncategorized spending is overspent EXPECT health does not count it as overspend`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        operations.create(OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 5_000, null, null), null, emptySet()))
        val expected = BudgetHealth.Tracked(december, Money(100_000, AMD), Money(0, AMD))

        // Do
        val actual = service.observeHealth().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending without category is observed EXPECT only the one up to today`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        currentDay.value = LocalDate(2026, 12, 20)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        val past = operations.create(OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 5_000, null, null), null, emptySet()))
        operations.create(OperationInput(LocalDate(2026, 12, 11), OperationDetails.Expense(card, 3_000, food, null), null, emptySet()))
        operations.create(OperationInput(LocalDate(2026, 12, 25), OperationDetails.Expense(card, 7_000, null, null), null, emptySet()))
        val expected = listOf(past)

        // Do
        val actual = service.observeUncategorized().first().map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN parent and child envelopes are overspent EXPECT each is counted once`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val parent = categories.create(foodInput)
        val child = categories.create(CategoryInput(parent, "Cafe", CategoryKind.EXPENSE, false, null, null))
        val card = accounts.create(cardInput)
        operations.create(OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 3_000, parent, null), null, emptySet()))
        operations.create(OperationInput(LocalDate(2026, 12, 11), OperationDetails.Expense(card, 2_000, child, null), null, emptySet()))
        val expected = BudgetHealth.Tracked(december, Money(100_000, AMD), Money(5_000, AMD))

        // Do
        val actual = service.observeHealth().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN archived category is overspent EXPECT health counts it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        operations.create(OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 4_000, food, null), null, emptySet()))
        categories.update(food, foodInput.copy(archived = true))
        val expected = BudgetHealth.Tracked(december, Money(100_000, AMD), Money(4_000, AMD))

        // Do
        val actual = service.observeHealth().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN today is before the budget start EXPECT health not started`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        currentDay.value = LocalDate(2026, 11, 20)
        val expected = BudgetHealth.NotStarted

        // Do
        val actual = service.observeHealth().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the month changes EXPECT health follows the new current month`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        currentDay.value = LocalDate(2026, 11, 30)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        operations.create(OperationInput(LocalDate(2026, 11, 10), OperationDetails.Expense(card, 5_000, food, null), null, emptySet()))
        val expected = listOf(
            BudgetHealth.Tracked(november, Money(100_000, AMD), Money(5_000, AMD)),
            BudgetHealth.Tracked(december, Money(95_000, AMD), Money(0, AMD)),
        )
        val health = async { service.observeHealth().take(2).toList() }
        advanceUntilIdle()

        // Do
        currentDay.value = LocalDate(2026, 12, 1)
        val actual = health.await()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation changes EXPECT health is recounted`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val food = categories.create(foodInput)
        accounts.create(cardInput)
        val expected = listOf(
            BudgetHealth.Tracked(december, Money(100_000, AMD), Money(0, AMD)),
            BudgetHealth.Tracked(december, Money(90_000, AMD), Money(0, AMD)),
        )
        val health = async { service.observeHealth().take(2).toList() }
        advanceUntilIdle()

        // Do
        service.setAllocated(food, december, Money(10_000, AMD))
        val actual = health.await()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation is added EXPECT health is recounted`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        val expected = listOf(
            BudgetHealth.Tracked(december, Money(100_000, AMD), Money(0, AMD)),
            BudgetHealth.Tracked(december, Money(100_000, AMD), Money(100_001, AMD)),
        )
        val health = async { service.observeHealth().take(2).toList() }
        advanceUntilIdle()

        // Do
        operations.create(
            OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 100_001, food, null), null, emptySet()),
        )
        val actual = health.await()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft expense counted EXPECT free money and envelope as after saving it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(60_000, AMD))))
        val input = OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 25_000, food, null), null, emptySet())
        val savedId = operations.create(input)
        val saved = (service.observeMonth(december).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val expected = saved.free.total to saved.envelopes.first { it.categoryId == food }.available.total
        operations.delete(savedId)

        // Do
        val draft = requireNotNull(service.observeDraft(december, flowOf(DraftChange(null, input))).first())
        val actual = (draft.after as BudgetMonth.Active).let { it.free.total to it.envelopes.first { e -> e.categoryId == food }.available.total }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft transfer out of the budget has no category EXPECT free money as after saving it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        val deposit = accounts.create(cardInput.copy(name = "Deposit", inBudget = false))
        val input = OperationInput(
            LocalDate(2026, 12, 10), OperationDetails.Transfer(card, 40_000, deposit, 40_000, null), null, emptySet(),
        )
        val savedId = operations.create(input)
        val saved = (service.observeMonth(december).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val expected = Money(60_000, AMD) to saved.free.total
        operations.delete(savedId)

        // Do
        val draft = requireNotNull(service.observeDraft(december, flowOf(DraftChange(null, input))).first())
        val actual = draft.free() to (draft.after as BudgetMonth.Active).free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft loan repayment has no category EXPECT free money counted as for an expense without one`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        val loan = accounts.create(cardInput.copy(name = "Loan", type = AccountType.LOAN, inBudget = false, startBalanceMinor = 0))
        val input = OperationInput(
            LocalDate(2026, 12, 10), OperationDetails.Transfer(card, 40_000, loan, 40_000, null), null, emptySet(),
        )
        val expected = Money(60_000, AMD) to Money(100_000, AMD)

        // Do
        val draft = requireNotNull(service.observeDraft(december, flowOf(DraftChange(null, input))).first())
        val actual = draft.free() to (draft.after as BudgetMonth.Active).free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense without category becomes a transfer from free money EXPECT free money as after saving the edit`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        val deposit = accounts.create(cardInput.copy(name = "Deposit", inBudget = false, startBalanceMinor = 0))
        val date = LocalDate(2026, 12, 10)
        val stored = operations.create(OperationInput(date, OperationDetails.Expense(card, 40_000, null, null), null, emptySet()))
        val edited = OperationInput(date, OperationDetails.Transfer(card, 40_000, deposit, 40_000, null), null, emptySet())
        val expected = Money(60_000, AMD) to Money(60_000, AMD)

        // Do
        val draft = requireNotNull(service.observeDraft(december, flowOf(DraftChange(stored, edited))).first())
        operations.update(stored, edited)
        val saved = (service.observeMonth(december).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val actual = draft.free() to saved.free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense without category is made smaller EXPECT free money as after saving the edit`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        val date = LocalDate(2026, 12, 10)
        val stored = operations.create(OperationInput(date, OperationDetails.Expense(card, 40_000, null, null), null, emptySet()))
        val edited = OperationInput(date, OperationDetails.Expense(card, 10_000, null, null), null, emptySet())
        val expected = Money(100_000, AMD) to Money(100_000, AMD)

        // Do
        val draft = requireNotNull(service.observeDraft(december, flowOf(DraftChange(stored, edited))).first())
        operations.update(stored, edited)
        val saved = (service.observeMonth(december).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val actual = draft.free() to saved.free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense without category becomes an income EXPECT free money as after saving the edit`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        val date = LocalDate(2026, 12, 10)
        val stored = operations.create(OperationInput(date, OperationDetails.Expense(card, 40_000, null, null), null, emptySet()))
        val edited = OperationInput(date, OperationDetails.Income(card, 40_000, null, null), null, emptySet())
        val expected = Money(140_000, AMD) to Money(140_000, AMD)

        // Do
        val draft = requireNotNull(service.observeDraft(december, flowOf(DraftChange(stored, edited))).first())
        operations.update(stored, edited)
        val saved = (service.observeMonth(december).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val actual = draft.free() to saved.free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense without category becomes a loan repayment EXPECT free money as after saving the edit`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        val loan = accounts.create(cardInput.copy(name = "Loan", type = AccountType.LOAN, inBudget = false, startBalanceMinor = 0))
        val date = LocalDate(2026, 12, 10)
        val stored = operations.create(OperationInput(date, OperationDetails.Expense(card, 40_000, null, null), null, emptySet()))
        val edited = OperationInput(date, OperationDetails.Transfer(card, 40_000, loan, 40_000, null), null, emptySet())
        val expected = Money(100_000, AMD) to Money(100_000, AMD)

        // Do
        val draft = requireNotNull(service.observeDraft(december, flowOf(DraftChange(stored, edited))).first())
        operations.update(stored, edited)
        val saved = (service.observeMonth(december).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val actual = draft.free() to saved.free.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited operation is in the draft EXPECT its old amount taken out`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(60_000, AMD))))
        val stored = operations.create(
            OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 30_000, food, null), null, emptySet()),
        )
        val edited = OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 50_000, food, null), null, emptySet())
        val expected = Money(10_000, AMD)

        // Do
        val draft = service.observeDraft(december, flowOf(DraftChange(stored, edited))).first()
        val actual = draft?.envelope(food)?.available?.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft is dated after today EXPECT the month without it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        currentDay.value = LocalDate(2026, 12, 10)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(60_000, AMD))))
        val future = OperationInput(LocalDate(2026, 12, 20), OperationDetails.Expense(card, 25_000, food, null), null, emptySet())
        val expected = Money(60_000, AMD)

        // Do
        val draft = service.observeDraft(december, flowOf(DraftChange(null, future))).first()
        val actual = draft?.envelope(food)?.available?.total

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft is a transfer between budget accounts EXPECT the month unchanged`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        val cash = accounts.create(cardInput.copy(name = "Cash"))
        val transfer = OperationInput(
            LocalDate(2026, 12, 10), OperationDetails.Transfer(card, 40_000, cash, 40_000, null), null, emptySet(),
        )

        // Do
        val draft = requireNotNull(service.observeDraft(december, flowOf(DraftChange(null, transfer))).first())
        val expected = draft.before
        val actual = draft.after

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft expense has no category EXPECT free money less its amount`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        val input = OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 30_000, null, null), null, emptySet())
        val expected = Money(70_000, AMD)

        // Do
        val draft = service.observeDraft(december, flowOf(DraftChange(null, input))).first()
        val actual = draft?.free()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN spending without category is overspent already EXPECT free money less only the draft amount`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val card = accounts.create(cardInput)
        operations.create(
            OperationInput(LocalDate(2026, 12, 5), OperationDetails.Expense(card, 20_000, null, null), null, emptySet()),
        )
        val input = OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(card, 30_000, null, null), null, emptySet())
        val expected = Money(70_000, AMD)

        // Do
        val draft = service.observeDraft(december, flowOf(DraftChange(null, input))).first()
        val actual = draft?.free()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN draft in other currency has no rate EXPECT draft without rate`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(december)
        val food = categories.create(foodInput)
        val usdCard = accounts.create(usdCardInput)
        val input = OperationInput(LocalDate(2026, 12, 10), OperationDetails.Expense(usdCard, 1_000, food, null), null, emptySet())

        // Do
        val actual = service.observeDraft(december, flowOf(DraftChange(null, input))).first()?.draftWithoutRate

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN budget settings missing EXPECT no draft budget`() = runTest(dispatcher) {
        // Do
        val actual = service.observeDraft(december, flowOf(DraftChange.NONE)).first()

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN envelopes go below zero in past and current months EXPECT the same figures as each budget month`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(november)
        currentDay.value = LocalDate(2026, 12, 10)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(10_000, AMD)), AllocationChange(food, december, Money(5_000, AMD))))
        operations.create(OperationInput(LocalDate(2026, 11, 20), OperationDetails.Expense(card, 25_000, food, null), null, emptySet()))
        operations.create(OperationInput(LocalDate(2026, 12, 5), OperationDetails.Expense(card, 7_000, food, null), null, emptySet()))
        val expected = listOf(november, december).associateWith { month ->
            ((service.observeMonth(month).first() as BudgetSnapshot.Ready).month as BudgetMonth.Active)
                .envelopes.filter { it.isOverspent }.associate { it.categoryId to it.available.total }
        }

        // Do
        val actual = service.observeOverspent().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget is not configured EXPECT no overspent envelopes`() = runTest(dispatcher) {
        // Prepare
        val expected = emptyMap<YearMonth, Map<CategoryId, Money>>()

        // Do
        val actual = service.observeOverspent().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month observed EXPECT the three months before it as observed on their own before the start too`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        listOf(9, 10, 11).forEach {
            operations.create(OperationInput(LocalDate(2026, it, 5), OperationDetails.Expense(card, 100L * it, food, null), null, emptySet()))
        }
        budget.setAllocations(listOf(AllocationChange(food, october, Money(5_000, AMD)), AllocationChange(food, november, Money(2_000, AMD))))
        val expected = listOf(september, october, november)
            .map { (service.observeMonth(it).first() as BudgetSnapshot.Ready).month }

        // Do
        val actual = (service.observeMonth(december).first() as BudgetSnapshot.Ready).previous

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelopes edited EXPECT only the changed ones told and written in one transaction`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        val taxi = categories.create(foodInput.copy(name = "Taxi"))
        val fun_ = categories.create(foodInput.copy(name = "Fun"))
        budget.setAllocations(listOf(AllocationChange(food, november, Money(1_000, AMD))))
        val emissions = mutableListOf<Int>()
        backgroundScope.launch { budget.observeAllocations(november, november).collect { emissions += it.size } }
        advanceUntilIdle()
        val expected = AllocationEdit(
            listOf(
                AllocationEdit.Change(cafe, november, Money(0, AMD), Money(300, AMD)),
                AllocationEdit.Change(taxi, november, Money(0, AMD), Money(400, AMD)),
            ),
        ) to listOf(1, 3)

        // Do
        val edit = service.edit(november) {
            mapOf(food to Money(1_000, AMD), cafe to Money(300, AMD), taxi to Money(400, AMD), fun_ to Money(0, AMD))
        }
        runCurrent()
        val actual = edit to emissions.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN change of an edit throws EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        categories.create(foodInput)
        val expected = emptyList<Money>()

        // Do
        assertFailsWith<DomainException.Conflict> { service.edit(november) { throw DomainException.Conflict("no") } }
        val actual = budget.observeAllocations(november, november).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two additions written at once EXPECT neither lost`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val add: (Map<CategoryId, Money>) -> Map<CategoryId, Money> = {
            mapOf(food to (it[food] ?: Money(0, AMD)) + Money(100, AMD))
        }
        val expected = listOf(Money(200, AMD))

        // Do
        val first = async { service.edit(november, add) }
        val second = async { service.edit(november, add) }
        first.await()
        second.await()
        val actual = budget.observeAllocations(november, november).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edit reverted EXPECT its month back as it was and other months untouched`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(1_000, AMD)), AllocationChange(food, december, Money(5_000, AMD))))
        val edit = service.edit(november) { mapOf(food to Money(5_000, AMD)) }
        val expected = listOf(november to Money(1_000, AMD), december to Money(5_000, AMD))

        // Do
        service.revert(edit)
        val actual = budget.observeAllocations(november, december).first().map { it.month to it.amount }.sortedBy { it.first }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one envelope changed after the edit EXPECT revert to leave it and put back the rest`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        val edit = service.edit(november) { mapOf(food to Money(300, AMD), cafe to Money(400, AMD)) }
        service.setAllocated(cafe, november, Money(900, AMD))
        val expected = mapOf(food to Money(0, AMD), cafe to Money(900, AMD))

        // Do
        service.revert(edit)
        val actual = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN every envelope changed after the edit EXPECT revert to fail with a conflict`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val edit = service.edit(november) { mapOf(food to Money(300, AMD)) }
        service.setAllocated(food, november, Money(900, AMD))

        // Do
        val action = suspend { service.revert(edit) }

        // Check
        assertFailsWith<DomainException.Conflict> { action() }
    }

    @Test
    fun `WHEN one end of a move changed EXPECT whole revert to write nothing and fail with a conflict`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        val edit = service.move(food, cafe, november, Money(400, AMD))
        service.setAllocated(cafe, november, Money(900, AMD))
        val expected = mapOf(food to Money(-400, AMD), cafe to Money(900, AMD))

        // Do
        assertFailsWith<DomainException.Conflict> { service.revert(edit, whole = true) }
        val actual = budget.observeAllocations(november, november).first().associate { it.categoryId to it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN money moved EXPECT both ends told before and after`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput)
        budget.setAllocations(listOf(AllocationChange(food, november, Money(1_000, AMD))))
        val expected = AllocationEdit(
            listOf(
                AllocationEdit.Change(food, november, Money(1_000, AMD), Money(600, AMD)),
                AllocationEdit.Change(cafe, november, Money(0, AMD), Money(400, AMD)),
            ),
        )

        // Do
        val actual = service.move(food, cafe, november, Money(400, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN release reverted EXPECT the current and later months back as they were`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(5_000, AMD)), AllocationChange(food, january, Money(700, AMD))))
        val edit = service.release(food)
        val expected = listOf(december to Money(5_000, AMD), january to Money(700, AMD))

        // Do
        service.revert(edit)
        val actual = budget.observeAllocations(december, january).first().map { it.month to it.amount }.sortedBy { it.first }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts typed EXPECT the month as it becomes once they are written`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        accounts.create(cardInput)
        val food = categories.create(foodInput)
        val cafe = categories.create(cafeInput.copy(parentId = food))
        budget.setAllocations(
            listOf(
                AllocationChange(food, november, Money(1_000, AMD)),
                // «Cafe» has no record this month.
                AllocationChange(food, december, Money(2_000, AMD)),
            ),
        )
        operations.create(OperationInput(LocalDate(2026, 12, 5), OperationDetails.Expense(accounts.observeAccounts().first().single().id, 4_000, cafe, null), null, emptySet()))
        val typed = mapOf(food to Money(9_000, AMD), cafe to Money(700, AMD))
        // The lines of a figure come in the order of the records, a typed one is not among them yet: the sums are compared.
        fun sums(snapshot: BudgetSnapshot): Pair<Money, Map<CategoryId, List<Money>>> {
            val month = (snapshot as BudgetSnapshot.Ready).month as BudgetMonth.Active
            return month.free.total to month.envelopes.associate { it.categoryId to listOf(it.allocated, it.covered, it.available).map(Figure::total) }
        }
        val counted = service.observeTyped(december, flowOf(typed)).first()

        // Do
        service.edit(december) { typed }
        val expected = typed to sums(service.latestMonth(december))
        val actual = counted.typed to sums(counted.snapshot)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amounts typed EXPECT nothing written`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        settings.setBudgetStartMonth(october)
        val food = categories.create(foodInput)
        budget.setAllocations(listOf(AllocationChange(food, december, Money(2_000, AMD))))
        val expected = listOf(Money(2_000, AMD))

        // Do
        service.observeTyped(december, flowOf(mapOf(food to Money(9_000, AMD)))).first()
        val actual = budget.observeAllocations(december, december).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }
}
