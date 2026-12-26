package app.moneta.feature.categories.state

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.di.ratesModule
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val walletInput = AccountInput("Wallet", AccountType.CASH, CurrencyCode("AMD"), true, false, 0, LocalDate(2026, 1, 1), null)

@OptIn(ExperimentalCoroutinesApi::class)
class PayeesViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@PayeesViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val payees = application.koin.get<PayeeRepository>()
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val categories = application.koin.get<CategoryRepository>()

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
    fun `WHEN duplicate merged EXPECT one payee with the operations of both`() = runTest(dispatcher) {
        // Prepare
        val wallet = accounts.create(walletInput)
        val latin = payees.create("Yerevan City")
        val cyrillic = payees.create("Ереван Сити")
        listOf(latin, cyrillic, cyrillic).forEach {
            operations.create(OperationInput(LocalDate(2026, 3, 1), OperationDetails.Expense(wallet, 1_000, null, it), null, emptySet()))
        }
        val viewModel = PayeesViewModel(payees, operations, recurring, categories)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf("Ереван Сити" to 3)

        // Do
        viewModel.merge(latin, cyrillic)
        advanceUntilIdle()
        val actual = viewModel.state.value.rows.map { it.name to it.operationCount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee with operations deleted EXPECT message to merge instead`() = runTest(dispatcher) {
        // Prepare
        val wallet = accounts.create(walletInput)
        val shop = payees.create("Shop")
        operations.create(OperationInput(LocalDate(2026, 3, 1), OperationDetails.Expense(wallet, 1_000, null, shop), null, emptySet()))
        val viewModel = PayeesViewModel(payees, operations, recurring, categories)
        val messages = mutableListOf<String>()
        backgroundScope.launch { viewModel.messages.collect { messages += it } }
        val expected = listOf("Получателя нельзя удалить: у него есть операции или регулярные платежи. Его можно объединить с другим.")

        // Do
        viewModel.delete(shop)
        advanceUntilIdle()
        val actual = messages.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN payee spent in a foreign currency EXPECT it counted by the rate that arrives later`() = runTest(dispatcher) {
        // Prepare
        val rates = koinApplication { modules(databaseModule(platform), ratesModule) }
        val exchangeRates = rates.koin.get<ExchangeRateRepository>()
        val ratedAccounts = rates.koin.get<AccountRepository>()
        val ratedPayees = rates.koin.get<PayeeRepository>()
        val ratedOperations = rates.koin.get<OperationRepository>()
        val card = ratedAccounts.create(walletInput.copy(currency = CurrencyCode("USD")))
        val shop = ratedPayees.create("Shop")
        ratedOperations.create(OperationInput(LocalDate(2026, 3, 1), OperationDetails.Expense(card, 1_000, null, shop), null, emptySet()))
        val spending = observePayeeSpending(
            ratedAccounts,
            rates.koin.get<SettingsRepository>(),
            exchangeRates,
            rates.koin.get<RateConverter>(),
            { flowOf(LocalDate(2026, 3, 10)) },
        )
        val viewModel = PayeeTableViewModel(
            ratedPayees,
            ratedOperations,
            rates.koin.get<RecurringOperationRepository>(),
            rates.koin.get<CategoryRepository>(),
            spending,
            { flowOf(LocalDate(2026, 3, 10)) },
            DirectoryEdits(rates.koin.get(), rates.koin.get(), ratedPayees, UndoHistory()),
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = listOf(Money(400_000, CurrencyCode("AMD")))

        // Do
        exchangeRates.upsert(
            ExchangeRateInput(LocalDate(2026, 3, 1), CurrencyCode("USD"), CurrencyCode("AMD"), FixedDecimal.parse("400"), RateSource.CBA),
        )
        advanceUntilIdle()
        val actual = viewModel.state.value.rows.map { it.spent }
        rates.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN merge asked twice in a row EXPECT it written once and no message`() = runTest(dispatcher) {
        // Prepare
        val shop = payees.create("Shop")
        val double = payees.create("Shop 1")
        val viewModel = tableViewModel()
        val messages = mutableListOf<String>()
        backgroundScope.launch { viewModel.messages.collect { messages += it } }
        var done = 0

        // Do
        viewModel.merge(listOf(double), shop) { done++ }
        viewModel.merge(listOf(double), shop) { done++ }
        advanceUntilIdle()
        val actual = done to messages.toList()

        // Check
        assertEquals(1 to emptyList<String>(), actual)
    }

    @Test
    fun `WHEN the kept payee is among the merged ones EXPECT the others merged into it`() = runTest(dispatcher) {
        // Prepare
        val shop = payees.create("Shop")
        val double = payees.create("Shop 1")
        val viewModel = tableViewModel()

        // Do
        viewModel.merge(listOf(shop, double), shop)
        advanceUntilIdle()
        val actual = payees.observePayees().first().map { it.name }

        // Check
        assertEquals(listOf("Shop"), actual)
    }

    private fun tableViewModel() = PayeeTableViewModel(
        payees,
        operations,
        recurring,
        categories,
        flowOf(null),
        { flowOf(LocalDate(2026, 3, 10)) },
        DirectoryEdits(categories, application.koin.get(), payees, UndoHistory()),
    )
}
