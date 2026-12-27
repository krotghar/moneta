package app.moneta.feature.analytics.state

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.analytics.AnalyticsService
import app.moneta.core.analytics.AnalyticsState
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
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.TagRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.seconds

private val AMD = CurrencyCode("AMD")
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val cardInput = AccountInput(
    "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
    startBalanceMinor = 100_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)

/** `AnalyticsSession` keeps the book shared this long after the last subscriber leaves. */
private val BOOK_KEPT_WITHOUT_SUBSCRIBERS = 30.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsSessionTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(this@AnalyticsSessionTest.dispatcher.scheduler)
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
    private val today = MutableStateFlow(LocalDate(2026, 11, 18))
    private var bookReadings = 0
    private val service = AnalyticsService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = application.koin.get<BudgetRepository>(),
        recurring = application.koin.get<RecurringOperationRepository>(),
        hidden = application.koin.get<HiddenRecurringPatternRepository>(),
        rates = application.koin.get<ExchangeRateRepository>(),
        today = {
            bookReadings++
            today
        },
        computeDispatcher = dispatcher,
    )

    @AfterTest
    fun tearDown() {
        application.close()
    }

    @Test
    fun `WHEN tab opened after sharing stopped and data unchanged EXPECT book built at prewarm`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 2_000, food, null), null, emptySet()),
        )
        val session = AnalyticsSession(
            service = service,
            accounts = accounts,
            categories = categories,
            payees = application.koin.get<PayeeRepository>(),
            tags = application.koin.get<TagRepository>(),
            scope = backgroundScope,
        )
        session.prewarm()
        testScheduler.runCurrent()
        val expected = (service.observeBook().first() as AnalyticsState.Ready).book
        testScheduler.advanceTimeBy(BOOK_KEPT_WITHOUT_SUBSCRIBERS)
        testScheduler.runCurrent()

        // Do
        val actual = (session.book.first() as AnalyticsState.Ready).book

        // Check
        assertSame(expected, actual)
    }

    @Test
    fun `WHEN prewarm done EXPECT book read once and nobody left watching the data`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        accounts.create(cardInput)
        val session = AnalyticsSession(
            service = service,
            accounts = accounts,
            categories = categories,
            payees = application.koin.get<PayeeRepository>(),
            tags = application.koin.get<TagRepository>(),
            scope = backgroundScope,
        )
        val expected = 1 to 0

        // Do
        session.prewarm()
        testScheduler.runCurrent()
        val actual = bookReadings to today.subscriptionCount.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation added right after prewarm EXPECT tab sees only freshly built book`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        val session = AnalyticsSession(
            service = service,
            accounts = accounts,
            categories = categories,
            payees = application.koin.get<PayeeRepository>(),
            tags = application.koin.get<TagRepository>(),
            scope = backgroundScope,
        )
        session.prewarm()
        testScheduler.runCurrent()
        val added = operations.create(
            OperationInput(LocalDate(2026, 11, 7), OperationDetails.Expense(card, 3_000, food, null), null, emptySet()),
        )
        val expected = listOf(setOf(added))

        // Do
        val seen = mutableListOf<AnalyticsState>()
        backgroundScope.launch { session.book.toList(seen) }
        testScheduler.runCurrent()
        val actual = seen.map { state -> (state as AnalyticsState.Ready).book.flows.map { it.operationId }.toSet() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sharing stopped after prewarm EXPECT no book kept for the next visit`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 2_000, food, null), null, emptySet()),
        )
        val session = AnalyticsSession(
            service = service,
            accounts = accounts,
            categories = categories,
            payees = application.koin.get<PayeeRepository>(),
            tags = application.koin.get<TagRepository>(),
            scope = backgroundScope,
        )
        val expected = emptyList<AnalyticsState>()

        // Do
        session.prewarm()
        testScheduler.advanceTimeBy(BOOK_KEPT_WITHOUT_SUBSCRIBERS)
        testScheduler.runCurrent()
        val actual = session.book.replayCache

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation added after sharing stopped EXPECT tab sees only freshly built book`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val food = categories.create(foodInput)
        val card = accounts.create(cardInput)
        val first = operations.create(
            OperationInput(LocalDate(2026, 11, 5), OperationDetails.Expense(card, 2_000, food, null), null, emptySet()),
        )
        val session = AnalyticsSession(
            service = service,
            accounts = accounts,
            categories = categories,
            payees = application.koin.get<PayeeRepository>(),
            tags = application.koin.get<TagRepository>(),
            scope = backgroundScope,
        )
        session.prewarm()
        testScheduler.advanceTimeBy(BOOK_KEPT_WITHOUT_SUBSCRIBERS)
        testScheduler.runCurrent()
        val second = operations.create(
            OperationInput(LocalDate(2026, 11, 7), OperationDetails.Expense(card, 3_000, food, null), null, emptySet()),
        )
        testScheduler.advanceUntilIdle()
        val expected = listOf(setOf(first, second))

        // Do
        val seen = mutableListOf<AnalyticsState>()
        backgroundScope.launch { session.book.toList(seen) }
        testScheduler.advanceUntilIdle()
        val actual = seen.map { state -> (state as AnalyticsState.Ready).book.flows.map { it.operationId }.toSet() }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN lookups not watched longer than book kept EXPECT none kept for the next visit`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val session = AnalyticsSession(
            service = service,
            accounts = accounts,
            categories = categories,
            payees = application.koin.get<PayeeRepository>(),
            tags = application.koin.get<TagRepository>(),
            scope = backgroundScope,
        )
        val watcher = backgroundScope.launch { session.refs.collect {} }
        testScheduler.advanceUntilIdle()
        val expected = emptyList<AnalyticsRefs>()

        // Do
        watcher.cancel()
        testScheduler.advanceTimeBy(BOOK_KEPT_WITHOUT_SUBSCRIBERS)
        testScheduler.runCurrent()

        // Check
        val actual = session.refs.replayCache
        assertEquals(expected, actual)
    }
}
