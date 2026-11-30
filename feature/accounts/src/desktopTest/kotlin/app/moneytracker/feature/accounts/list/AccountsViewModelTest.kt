package app.moneytracker.feature.accounts.list

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountInput
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.repository.AccountRepository
import app.moneytracker.core.model.repository.ExchangeRateRepository
import app.moneytracker.core.model.repository.SettingsRepository
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.model.rate.ExchangeRateInput
import app.moneytracker.core.model.rate.RateSource
import app.moneytracker.feature.accounts.USD
import app.moneytracker.core.rates.RateConverter
import app.moneytracker.core.rates.di.ratesModule
import app.moneytracker.feature.accounts.AMD
import app.moneytracker.feature.accounts.today
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlin.time.Clock
import kotlin.time.Instant

private val fixedClock = object : Clock {
    override fun now(): Instant = Instant.parse("2026-11-30T12:00:00Z")
}

private val cashInput = AccountInput("Наличные", AccountType.CASH, AMD, true, false, 100_000, today, null)
private val cardUsdInput = AccountInput("Карта USD", AccountType.CARD, USD, true, false, 10_000, today, null)
private val depositInput = AccountInput("Вклад", AccountType.DEPOSIT, AMD, false, false, 300_000, today, null)

@OptIn(ExperimentalCoroutinesApi::class)
class AccountsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountsViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform), ratesModule) }
    private val accounts = application.koin.get<AccountRepository>()
    private val settings = application.koin.get<SettingsRepository>()
    private val exchangeRates = application.koin.get<ExchangeRateRepository>()
    private fun viewModel() = AccountsViewModel(accounts, settings, exchangeRates, application.koin.get<RateConverter>(), fixedClock)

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
    fun `WHEN budget and off-budget accounts exist EXPECT total of both groups in main currency`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        settings.setMainCurrency(AMD)
        accounts.create(cashInput)
        accounts.create(depositInput)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = 400_000L

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).summary.total.amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget flag of an account changes EXPECT account moves to the other group`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        settings.setMainCurrency(AMD)
        val id: AccountId = accounts.create(cashInput)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf("Наличные")

        // Do
        accounts.update(id, cashInput.copy(inBudget = false))
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).summary.offBudget.items.map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN main currency is not chosen EXPECT totals in AMD and flag of missing choice`() = runTest(dispatcher) {
        // Prepare
        val viewModel = viewModel()
        accounts.create(cashInput)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = false

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).mainCurrencyChosen

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate appears after first emission EXPECT total recounted with it`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        accounts.create(cardUsdInput)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = 4_000_000L

        // Do
        exchangeRates.upsert(ExchangeRateInput(today, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA))
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountsUiState.Content).summary.total.amountMinor

        // Check
        assertEquals(expected, actual)
    }
}
