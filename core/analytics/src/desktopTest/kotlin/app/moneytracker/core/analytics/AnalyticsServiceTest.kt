package app.moneytracker.core.analytics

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
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.core.model.repository.CategoryRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.HiddenRecurringPatternRepository
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.repository.RecurringOperationRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.analytics.report.recurring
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
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private val AMD = CurrencyCode("AMD")
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val cardInput = AccountInput(
    "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
    startBalanceMinor = 100_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)

class AnalyticsServiceTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        // A separate dispatcher on the same scheduler makes every database call a real suspension point.
        override val dispatcher: CoroutineDispatcher = StandardTestDispatcher(this@AnalyticsServiceTest.dispatcher.scheduler)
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
    private val currentDay = MutableStateFlow(LocalDate(2026, 11, 18))
    private val service = AnalyticsService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = application.koin.get<BudgetRepository>(),
        recurring = application.koin.get<RecurringOperationRepository>(),
        hidden = application.koin.get<HiddenRecurringPatternRepository>(),
        rates = application.koin.get<ExchangeRateRepository>(),
        today = { currentDay },
        computeDispatcher = dispatcher,
    )

    @AfterTest
    fun tearDown() {
        application.close()
    }

    @Test
    fun `WHEN expense stored EXPECT it is in the book`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        val id = operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 2_000, food, null), null, emptySet()),
        )
        val expected = listOf(id)

        // Do
        val state = service.observeBook().first()
        assertIs<AnalyticsState.Ready>(state)
        val actual = state.book.flows.map { it.operationId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN main currency missing EXPECT not configured`() = runTest(dispatcher) {
        // Prepare
        val expected = AnalyticsState.NotConfigured

        // Do
        val actual = service.observeBook().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date of a planned expense comes EXPECT the book counts it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        operations.create(
            OperationInput(LocalDate(2026, 11, 25), OperationDetails.Expense(card, 2_000, food, null), null, emptySet()),
        )
        val expected = listOf(0, 1)
        val counts = async {
            service.observeBook().map { (it as AnalyticsState.Ready).book.flows.size }.take(2).toList()
        }
        advanceUntilIdle()

        // Do
        currentDay.value = LocalDate(2026, 11, 25)
        val actual = counts.await()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN pattern hidden EXPECT it moves to hidden`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        listOf(LocalDate(2026, 8, 10), LocalDate(2026, 9, 10), LocalDate(2026, 10, 10)).forEach { date ->
            operations.create(OperationInput(date, OperationDetails.Expense(card, 1_000_000, food, null), "netflix", emptySet()))
        }
        val expected = Pair(0, 1)
        val key = (service.observeBook().first() as AnalyticsState.Ready).book.recurring().patterns.single().key

        // Do
        service.hidePattern(key)
        val report = (service.observeBook().first() as AnalyticsState.Ready).book.recurring()
        val actual = Pair(report.patterns.size, report.hidden.size)

        // Check
        assertEquals(expected, actual)
    }
}
