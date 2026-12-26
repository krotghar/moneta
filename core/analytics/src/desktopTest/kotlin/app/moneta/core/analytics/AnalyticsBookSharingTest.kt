package app.moneta.core.analytics

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.BudgetRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.HiddenRecurringPatternRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val cardInput = AccountInput(
    "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
    startBalanceMinor = 100_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsBookSharingTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(this@AnalyticsBookSharingTest.dispatcher.scheduler)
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
    private val tags = application.koin.get<TagRepository>()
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
    fun `WHEN operation with tag edited while book observed EXPECT one new book`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        val trip = tags.create(TagInput("trip", false))
        val work = tags.create(TagInput("work", false))
        val id = operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 2_000, food, null), null, setOf(trip)),
        )
        val collected = mutableListOf<AnalyticsState>()
        backgroundScope.launch { service.observeBook().toList(collected) }
        advanceUntilIdle()
        val before = collected.size

        // Do
        operations.update(
            id,
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 3_000, food, null), "edited", setOf(work)),
        )
        advanceUntilIdle()

        // Check
        val expected = 1
        val actual = collected.size - before
        assertEquals(expected, actual)
    }

    private fun OperationInput.withAmount(amount: Long) = copy(details = (details as OperationDetails.Expense).copy(amountMinor = amount))

    @Test
    fun `WHEN 50 edits in a row and a slow subscriber EXPECT a few books and the last one right`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        val input = OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 1, food, null), null, emptySet())
        val id = operations.create(input)
        val amounts = mutableListOf<Long>()
        backgroundScope.launch {
            service.observeBook().collect { state ->
                amounts += (state as AnalyticsState.Ready).book.flows.single().amount.amountMinor
                delay(1_000)
            }
        }
        testScheduler.runCurrent()

        // Do
        repeat(50) {
            operations.update(id, input.withAmount(100L + it))
            delay(10)
        }
        testScheduler.advanceTimeBy(60_000)
        val actual = (amounts.size <= 5) to amounts.last()

        // Check
        val expected = true to 149L
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 50 edits come without a pause EXPECT books of the data in between not built`() = runTest(StandardTestDispatcher(dispatcher.scheduler)) {
        // Prepare
        val queue = StandardTestDispatcher(testScheduler)
        val queued = AnalyticsService(
            settings, accounts, categories, operations, application.koin.get(), application.koin.get(), application.koin.get(),
            application.koin.get(), { currentDay }, queue,
        )
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        val input = OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 1, food, null), null, emptySet())
        val id = operations.create(input)
        val books = mutableListOf<AnalyticsState>()
        backgroundScope.launch { queued.observeBook().toList(books) }
        testScheduler.advanceTimeBy(1)

        // Do
        repeat(50) {
            operations.update(id, input.withAmount(100L + it))
            yield()
        }
        testScheduler.advanceTimeBy(1)
        val actual = (books.size <= 5) to (books.last() as AnalyticsState.Ready).book.flows.single().amount.amountMinor

        // Check
        val expected = true to 149L
        assertEquals(expected, actual)
    }
}
