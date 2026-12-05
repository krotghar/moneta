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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

private val AMD = CurrencyCode("AMD")
private val foodInput = CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null)
private val cardInput = AccountInput(
    "Card", AccountType.CARD, AMD, inBudget = true, archived = false,
    startBalanceMinor = 100_000, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)

/** `AnalyticsSession` keeps the book shared this long after the last subscriber leaves. */
private val BOOK_KEPT = 30.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ReportViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(this@ReportViewModelTest.dispatcher.scheduler)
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
    private val service = AnalyticsService(
        settings = settings,
        accounts = accounts,
        categories = categories,
        operations = operations,
        budget = application.koin.get<BudgetRepository>(),
        recurring = application.koin.get<RecurringOperationRepository>(),
        hidden = application.koin.get<HiddenRecurringPatternRepository>(),
        rates = application.koin.get<ExchangeRateRepository>(),
        today = { MutableStateFlow(LocalDate(2026, 11, 18)) },
        computeDispatcher = dispatcher,
    )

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
    fun `WHEN report not watched longer than session keeps book EXPECT loading again`() = runTest(dispatcher) {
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
        val viewModel = ReportViewModel(session, Unit, dispatcher) { book, _, _ -> book.flows.size }
        val watcher = backgroundScope.launch { viewModel.state.collect {} }
        testScheduler.advanceUntilIdle()
        val watchedReady = viewModel.state.value is ReportState.Ready
        val expected = listOf(true, ReportState.Loading)

        // Do
        watcher.cancel()
        testScheduler.advanceTimeBy(BOOK_KEPT)
        testScheduler.runCurrent()

        // Check
        val actual = listOf(watchedReady, viewModel.state.value)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation added while report not watched for less than book kept EXPECT report counts it`() = runTest(dispatcher) {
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
        val viewModel = ReportViewModel(session, Unit, dispatcher) { book, _, _ -> book.flows.size }
        val watcher = backgroundScope.launch { viewModel.state.collect {} }
        testScheduler.advanceUntilIdle()
        watcher.cancel()
        testScheduler.advanceTimeBy(BOOK_KEPT / 2)
        testScheduler.runCurrent()
        val expected = 2

        // Do
        operations.create(
            OperationInput(LocalDate(2026, 11, 7), OperationDetails.Expense(card, 3_000, food, null), null, emptySet()),
        )
        testScheduler.runCurrent()

        // Check
        val actual = (viewModel.state.value as ReportState.Ready).data.report
        assertEquals(expected, actual)
    }
}
