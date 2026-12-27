package app.moneta.feature.accounts.card

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.account.LoanTerms
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.PaymentSystem
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.feature.accounts.logic.state
import kotlinx.coroutines.cancel
import kotlinx.coroutines.yield
import app.moneta.core.model.rate.Bank
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RateTable
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.accounts.AMD
import app.moneta.feature.accounts.USD
import app.moneta.feature.accounts.editor.SaveResult
import app.moneta.feature.accounts.logic.AccountForm
import app.moneta.feature.accounts.logic.PaymentChoice
import app.moneta.feature.accounts.today
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

private val fixedClock = object : Clock {
    override fun now(): Instant = Instant.parse("2026-11-30T12:00:00Z")
}

private val cardUsdInput = AccountInput("Карта USD", AccountType.CARD, USD, true, false, 120_140, today, null)
private val yesterday = today.minus(DatePeriod(days = 1))
private val tomorrow = today.plus(DatePeriod(days = 1))
private val depositInput = AccountInput("Вклад", AccountType.DEPOSIT, AMD, true, false, 0, today, null)

private fun rentInput(account: AccountId) =
    RecurringOperationInput(OperationDetails.Expense(account, 8_000, null, null), null, RecurrenceRule(today, today, PeriodUnit.MONTH, 1))

@OptIn(ExperimentalCoroutinesApi::class)
class AccountCardViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = this@AccountCardViewModelTest.dispatcher
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform), ratesModule) }
    private val accounts = application.koin.get<AccountRepository>()
    private val operations = application.koin.get<OperationRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val settings = application.koin.get<SettingsRepository>()
    private val exchangeRates = application.koin.get<ExchangeRateRepository>()
    private val recurringRules = application.koin.get<RecurringOperationRepository>()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        application.close()
    }

    private val undo = UndoHistory()

    private fun viewModel(
        id: AccountId,
        day: Flow<LocalDate> = flowOf(today),
        repo: AccountRepository = accounts,
        rules: RecurringOperationRepository = recurringRules,
    ) =
        AccountCardViewModel(
            id,
            repo,
            operations,
            categories,
            settings,
            exchangeRates,
            application.koin.get<RateConverter>(),
            fixedClock,
            { day },
            RecurringPlanner(recurringRules, { day }),
            rules,
            application.koin.get<PayeeRepository>(),
            undo,
        )

    /** The account as an edit form with «Учитывать в бюджете» switched off. */
    private suspend fun offBudgetForm(id: AccountId): AccountForm = AccountForm.of(accounts.observeAccount(id).first()!!).copy(inBudget = false)

    private fun expense(id: AccountId) = OperationInput(today, OperationDetails.Expense(id, 1_000, null, null), null, emptySet())

    /** One operation per day, going back from today, so the rounding of a page to whole days does not change the count. */
    private suspend fun createOnDistinctDays(id: AccountId, count: Int) {
        repeat(count) { index ->
            operations.create(OperationInput(today.minus(DatePeriod(days = index)), OperationDetails.Expense(id, 1_000, null, null), null, emptySet()))
        }
    }

    @Test
    fun `WHEN account has no operations and flag switched off in form EXPECT flag changed at once`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val expected = false

        // Do
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has operations and flag switched off in form EXPECT confirmation pending`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected: Boolean? = false

        // Do
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).confirmBudgetChange

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has operations and flag switched off in form EXPECT flag unchanged until confirmed`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val expected = true

        // Do
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget change dismissed EXPECT flag unchanged`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()
        val expected = true

        // Do
        viewModel.dismissBudgetChange()
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget change dismissed EXPECT no confirmation pending`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()

        // Do
        viewModel.dismissBudgetChange()
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).confirmBudgetChange

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN budget change confirmed EXPECT edited fields saved with the flag`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        viewModel.save(offBudgetForm(id).copy(name = "Вклад 2"))
        advanceUntilIdle()
        val expected = "Вклад 2"

        // Do
        viewModel.confirmBudgetChange()
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget change confirmed EXPECT flag changed`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()
        val expected = false

        // Do
        viewModel.confirmBudgetChange()
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency changed on account with operations EXPECT currency message`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(currency = "USD")
        val expected = "Валюту нельзя сменить: у счёта есть операции. Заведите новый счёт в нужной валюте."

        // Do
        viewModel.save(form)
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account with operations deleted EXPECT delete message`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val expected = "Счёт нельзя удалить: на него ссылаются операции. Его можно скрыть."

        // Do
        viewModel.delete()
        val actual = viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more operations than a page EXPECT the first page`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        createOnDistinctDays(id, HISTORY_PAGE_SIZE + 1)
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = HISTORY_PAGE_SIZE

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).operations.sumOf { it.rows.size }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN more operations than a page EXPECT more to load`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        createOnDistinctDays(id, HISTORY_PAGE_SIZE + 1)
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = true

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).hasMore

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN next page requested EXPECT every operation`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        createOnDistinctDays(id, HISTORY_PAGE_SIZE + 1)
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = HISTORY_PAGE_SIZE + 1

        // Do
        viewModel.loadMore()
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).operations.sumOf { it.rows.size }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN next page requested EXPECT nothing more to load`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        createOnDistinctDays(id, HISTORY_PAGE_SIZE + 1)
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = false

        // Do
        viewModel.loadMore()
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).hasMore

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations fit a page EXPECT all of them at once`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        createOnDistinctDays(id, 3)
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = 3

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).operations.sumOf { it.rows.size }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations fit a page EXPECT nothing more to load`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        createOnDistinctDays(id, 3)
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = false

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).hasMore

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account with operations edited with other budget flag EXPECT other fields wait for confirmation too`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(name = "Вклад 2", inBudget = false)
        val expected = "Вклад"

        // Do
        viewModel.save(form)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited account saved EXPECT name changed`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(name = "Вклад 2")
        val expected = "Вклад 2"

        // Do
        viewModel.save(form)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.name

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited card saved with bank and payment system EXPECT rate settings stored`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput)
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(rateBank = Bank.IDBANK, paymentChoice = PaymentChoice.Mastercard)
        val expected = Pair<Bank?, PaymentSystem?>(Bank.IDBANK, PaymentSystem.MASTERCARD)

        // Do
        viewModel.save(form)
        advanceUntilIdle()
        val account = accounts.observeAccount(id).first()!!
        val actual = Pair(account.rateBank, account.paymentSystem)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited account outside budget saved with savings switched off EXPECT savings off`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput.copy(inBudget = false))
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(countInSavings = false)
        val expected = false

        // Do
        viewModel.save(form)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.countInSavings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited account outside budget saved with savings untouched EXPECT savings unchanged`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput.copy(inBudget = false))
        accounts.updateCountInSavings(id, false)
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(name = "Карта 2")
        val expected = false

        // Do
        viewModel.save(form)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.countInSavings

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign account has rate for today EXPECT balance converted by that rate`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val id = accounts.create(cardUsdInput)
        exchangeRates.upsert(ExchangeRateInput(today, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected: Money? = Money(48_056_000, AMD)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).convertedBalance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is in main currency EXPECT no converted balance`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected: Money? = null

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).convertedBalance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign account has no rate EXPECT no converted balance`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val id = accounts.create(cardUsdInput)
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected: Money? = null

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).convertedBalance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate appears after first emission EXPECT balance converted`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val id = accounts.create(cardUsdInput)
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected: Money? = Money(48_056_000, AMD)

        // Do
        exchangeRates.upsert(ExchangeRateInput(today, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA))
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).convertedBalance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income is dated after today EXPECT balance does not include it`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(OperationInput(today, OperationDetails.Income(id, 2_000, null, null), null, emptySet()))
        operations.create(OperationInput(tomorrow, OperationDetails.Income(id, 300_000, null, null), null, emptySet()))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = Money(2_000, AMD)

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).balance

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations are dated after today EXPECT they are planned with their date and not in the history`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(OperationInput(today, OperationDetails.Income(id, 2_000, null, null), null, emptySet()))
        val salary = operations.create(OperationInput(tomorrow, OperationDetails.Income(id, 300_000, null, null), null, emptySet()))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = Triple(
            listOf(salary to RuDates.shortDate(tomorrow, today)),
            Money(300_000, AMD),
            listOf(listOf(2_000L)),
        )

        // Do
        advanceUntilIdle()
        val content = viewModel.state.value as AccountCardUiState.Content
        val actual = Triple(
            content.planned?.rows?.filterIsInstance<AccountPlannedRow.Future>()?.map { it.row.id to it.badge },
            content.planned?.total,
            content.operations.map { day -> day.rows.map { it.amount.amountMinor } },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the date of a planned income comes EXPECT it moves to the history and the balance`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(OperationInput(tomorrow, OperationDetails.Income(id, 300_000, null, null), null, emptySet()))
        val currentDay = MutableStateFlow(today)
        val viewModel = viewModel(id, currentDay)
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = Triple(null, listOf(listOf(300_000L)), Money(300_000, AMD))

        // Do
        currentDay.value = tomorrow
        advanceUntilIdle()
        val content = viewModel.state.value as AccountCardUiState.Content
        val actual = Triple(content.planned, content.operations.map { day -> day.rows.map { it.amount.amountMinor } }, content.balance)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations on two dates EXPECT two days with feed headers and no date in captions`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(OperationInput(today, OperationDetails.Expense(id, 1_000, null, null), null, emptySet()))
        operations.create(OperationInput(yesterday, OperationDetails.Income(id, 2_000, null, null), null, emptySet()))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(
            RuDates.dayHeader(today, today) to listOf("расход"),
            RuDates.dayHeader(yesterday, today) to listOf("доход"),
        )

        // Do
        advanceUntilIdle()
        val actual = (viewModel.state.value as AccountCardUiState.Content).operations.map { day -> day.header to day.rows.map { it.subtitle } }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN editing mode toggled EXPECT rates not loaded again`() = runTest(dispatcher) {
        // Prepare
        settings.setMainCurrency(AMD)
        val id = accounts.create(cardUsdInput)
        exchangeRates.upsert(ExchangeRateInput(today, USD, AMD, FixedDecimal.parse("400"), RateSource.CBA))
        val real = application.koin.get<RateConverter>()
        var calls = 0
        val counting = object : RateConverter {
            override suspend fun convert(amount: Money, target: CurrencyCode, date: kotlinx.datetime.LocalDate): Conversion {
                calls++
                return real.convert(amount, target, date)
            }

            override suspend fun table(currencies: Set<CurrencyCode>, until: kotlinx.datetime.LocalDate): RateTable {
                calls++
                return real.table(currencies, until)
            }
        }
        val viewModel = AccountCardViewModel(
            id,
            accounts,
            operations,
            categories,
            settings,
            exchangeRates,
            counting,
            fixedClock,
            { flowOf(today) },
            RecurringPlanner(recurringRules, { flowOf(today) }),
            recurringRules,
            application.koin.get<PayeeRepository>(),
            undo,
        )
        backgroundScope.launch { viewModel.state.collect {} }
        advanceUntilIdle()
        val expected = calls

        // Do
        viewModel.startEdit()
        viewModel.cancelEdit()
        advanceUntilIdle()
        val actual = calls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rules of two accounts are awaited EXPECT the card lists only the occurrences touching its account`() = runTest(dispatcher) {
        // Prepare
        val own = accounts.create(depositInput)
        val other = accounts.create(cardUsdInput)
        val ownRule = recurringRules.create(
            RecurringOperationInput(OperationDetails.Expense(own, 8_000, null, null), null, RecurrenceRule(tomorrow, null, PeriodUnit.MONTH, 1)),
        )
        recurringRules.create(
            RecurringOperationInput(OperationDetails.Expense(other, 500, null, null), null, RecurrenceRule(tomorrow, null, PeriodUnit.MONTH, 1)),
        )
        val viewModel = viewModel(own)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = listOf(OccurrenceKey(ownRule, tomorrow))

        // Do
        advanceUntilIdle()
        val content = viewModel.state.value as AccountCardUiState.Content
        val actual = content.planned?.rows?.filterIsInstance<AccountPlannedRow.Recurring>()?.map { it.row.key }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is skipped from the card EXPECT its row gone and the skip reported`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val rule = recurringRules.create(
            RecurringOperationInput(OperationDetails.Expense(id, 8_000, null, null), null, RecurrenceRule(today, today, PeriodUnit.MONTH, 1)),
        )
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val skipped = mutableListOf<OccurrenceKey>()
        backgroundScope.launch { viewModel.skipped.collect { skipped += it } }
        advanceUntilIdle()
        val key = OccurrenceKey(rule, today)
        val expected = Pair(null, listOf(key))

        // Do
        viewModel.skip(key)
        advanceUntilIdle()
        val actual = Pair((viewModel.state.value as AccountCardUiState.Content).planned, skipped.toList())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN posted occurrence is skipped from the card EXPECT already posted message and no skip reported`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val details = OperationDetails.Expense(id, 8_000, null, null)
        val rule = recurringRules.create(RecurringOperationInput(details, null, RecurrenceRule(today, today, PeriodUnit.MONTH, 1)))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val skipped = mutableListOf<OccurrenceKey>()
        backgroundScope.launch { viewModel.skipped.collect { skipped += it } }
        advanceUntilIdle()
        recurringRules.post(rule, today, OperationInput(today, details, null, emptySet()))
        val expected = "Уже проведена" to emptyList<OccurrenceKey>()

        // Do
        viewModel.skip(OccurrenceKey(rule, today))
        advanceUntilIdle()
        val actual = viewModel.messages.first() to skipped.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited deposit saved with a goal EXPECT goal stored`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!)
            .copy(goalOn = true, goalAmount = "3 000 000", goalDate = LocalDate(2027, 6, 15))
        val expected = AccountGoal(300_000_000, LocalDate(2027, 6, 15))

        // Do
        viewModel.save(form)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.goal

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deposit schedule toggled EXPECT it expanded`() = runTest(dispatcher) {
        // Prepare
        val terms = LoanTerms(FixedDecimal.parse("9"), LocalDate(2025, 6, 15), 24, PeriodUnit.MONTH, true, 1, PeriodUnit.MONTH)
        val id = accounts.create(depositInput.copy(startBalanceMinor = 200_000_000, loanTerms = terms))
        val viewModel = viewModel(id)
        backgroundScope.launch { viewModel.state.collect {} }
        val expected = true

        // Do
        advanceUntilIdle()
        viewModel.toggleSchedule()
        advanceUntilIdle()
        val actual = ((viewModel.state.value as AccountCardUiState.Content).plan as CardPlan.Deposit).expanded

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN imported loan in days is saved with a new name EXPECT it saved with terms plan and goal unchanged`() = runTest(dispatcher) {
        // Prepare
        val terms = LoanTerms(FixedDecimal.parse("14"), LocalDate(2024, 10, 31), 1800, PeriodUnit.DAY, true, 1, PeriodUnit.MONTH)
        val id = accounts.create(depositInput.copy(name = "Кредит", type = AccountType.LOAN, startBalanceMinor = -185_000_000, loanTerms = terms))
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(name = "Кредит 2")
        val expected = Pair("Кредит 2", Triple(terms, null, null))

        // Do
        viewModel.save(form)
        advanceUntilIdle()
        val after = accounts.observeAccount(id).first()!!
        val actual = Pair(after.name, Triple(after.loanTerms, after.loanPlan, after.goal))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan with a stored plan and payment day 31 is saved with a new name EXPECT terms and plan unchanged and planning not written`() =
        runTest(dispatcher) {
            // Prepare
            val terms = LoanTerms(FixedDecimal.parse("14"), LocalDate(2024, 10, 31), 60, PeriodUnit.MONTH, false, null, null)
            val plan = LoanPlan(300_000_000, LoanPaymentKind.ANNUITY, 6_430_000)
            val id = accounts.create(depositInput.copy(name = "Кредит", type = AccountType.LOAN, startBalanceMinor = -185_000_000, loanTerms = terms))
            accounts.updatePlanning(id, null, plan)
            var planningWrites = 0
            val counting = object : AccountRepository by accounts {
                override suspend fun updatePlanning(id: AccountId, goal: AccountGoal?, loanPlan: LoanPlan?) {
                    planningWrites++
                    accounts.updatePlanning(id, goal, loanPlan)
                }
            }
            val viewModel = viewModel(id, repo = counting)
            val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(name = "Кредит 2")
            val expected = Triple("Кредит 2", terms to plan, 0)

            // Do
            viewModel.save(form)
            advanceUntilIdle()
            val after = accounts.observeAccount(id).first()!!
            val actual = Triple(after.name, after.loanTerms to after.loanPlan, planningWrites)

            // Check
            assertEquals(expected, actual)
        }

    private fun TestScope.answersOf(viewModel: AccountCardViewModel): List<SaveResult> {
        val results = mutableListOf<SaveResult>()
        backgroundScope.launch { viewModel.saveResults.collect { results += it } }
        return results
    }

    private suspend fun formOf(id: AccountId): AccountForm = AccountForm.of(accounts.observeAccount(id).first()!!)

    @Test
    fun `WHEN edited account saved EXPECT save answered`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val results = answersOf(viewModel)
        val expected = listOf<SaveResult>(SaveResult.Saved(id))

        // Do
        viewModel.save(formOf(id).copy(name = "Вклад 2"))
        advanceUntilIdle()
        runCurrent()
        val actual = results.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN form is invalid EXPECT save answered with the field at fault`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val results = answersOf(viewModel)
        val expected = listOf<SaveResult>(SaveResult.Failed("currency"))

        // Do
        viewModel.save(formOf(id).copy(currency = "A"))
        advanceUntilIdle()
        runCurrent()
        val actual = results.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN write is rejected EXPECT save answered as failed`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val results = answersOf(viewModel)
        val expected = listOf<SaveResult>(SaveResult.Failed("currency"))

        // Do
        viewModel.save(formOf(id).copy(currency = "USD"))
        advanceUntilIdle()
        runCurrent()
        val actual = results.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN save comes while another one runs EXPECT both answered`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val results = answersOf(viewModel)
        val form = formOf(id).copy(name = "Вклад 2")
        val expected = listOf(SaveResult.Failed(), SaveResult.Saved(id))

        // Do
        viewModel.save(form)
        viewModel.save(form)
        advanceUntilIdle()
        runCurrent()
        val actual = results.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget dialog is open EXPECT save not answered yet`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val results = answersOf(viewModel)
        val expected = emptyList<SaveResult>()

        // Do
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()
        runCurrent()
        val actual = results.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget change dismissed EXPECT save answered as failed`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val results = answersOf(viewModel)
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()
        val expected = listOf<SaveResult>(SaveResult.Failed())

        // Do
        viewModel.dismissBudgetChange()
        advanceUntilIdle()
        runCurrent()
        val actual = results.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget change confirmed EXPECT save answered`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val results = answersOf(viewModel)
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()
        val expected = listOf<SaveResult>(SaveResult.Saved(id))

        // Do
        viewModel.confirmBudgetChange()
        advanceUntilIdle()
        runCurrent()
        val actual = results.toList()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is hidden while the form is typed EXPECT typed text kept`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val typed = formOf(id).copy(name = "Копилка")
        viewModel.draft.edit(typed, formOf(id))
        val expected = "Копилка" to true

        // Do
        viewModel.archive()
        advanceUntilIdle()
        val actual = viewModel.draft.value(formOf(id)).let { it.name to it.archived }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edit cancelled EXPECT draft dropped`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val initial = formOf(id)
        viewModel.draft.edit(initial.copy(name = "Копилка"), initial)
        val expected = initial

        // Do
        viewModel.cancelEdit()
        val actual = viewModel.draft.value(initial)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edited account saved EXPECT draft dropped`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val initial = formOf(id)
        val typed = initial.copy(name = "Копилка")
        viewModel.draft.edit(typed, initial)
        val expected = false

        // Do
        viewModel.save(typed)
        advanceUntilIdle()
        val actual = viewModel.draft.dirty(initial)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the same account is edited a second time EXPECT the second save answered and stored`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val viewModel = viewModel(id)
        val results = answersOf(viewModel)
        viewModel.startEdit()
        viewModel.save(formOf(id).copy(name = "Первая"))
        advanceUntilIdle()
        viewModel.cancelEdit()
        viewModel.startEdit()
        val expected = listOf<SaveResult>(SaveResult.Saved(id), SaveResult.Saved(id)) to "Вторая"

        // Do
        viewModel.save(formOf(id).copy(name = "Вторая"))
        advanceUntilIdle()
        runCurrent()
        val actual = results.toList() to accounts.observeAccount(id).first()!!.name

        // Check
        assertEquals(expected, actual)
    }

    private val savingsTerms = LoanTerms(FixedDecimal.parse("9"), today, null, null, true, 1, PeriodUnit.MONTH)

    /** The family changes the deposit on another device. */
    private suspend fun changeRate(id: AccountId, rate: String) {
        val terms = savingsTerms.copy(interestRatePercent = FixedDecimal.parse(rate))
        accounts.update(id, depositInput.copy(loanTerms = terms))
    }

    @Test
    fun `WHEN the rate changed elsewhere while the name was typed EXPECT the new rate and the typed name`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput.copy(loanTerms = savingsTerms))
        val viewModel = viewModel(id)
        val typed = formOf(id).copy(name = "Копилка")
        changeRate(id, "11")
        val expected = "Копилка" to FixedDecimal.parse("11")

        // Do
        viewModel.save(typed)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.let { it.name to it.loanTerms?.interestRatePercent }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the typed rate was also changed elsewhere EXPECT the typed one`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput.copy(loanTerms = savingsTerms))
        val viewModel = viewModel(id)
        val typed = formOf(id).copy(rate = "10")
        changeRate(id, "11")
        val expected = FixedDecimal.parse("10")

        // Do
        viewModel.save(typed)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.loanTerms?.interestRatePercent

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the second edit meets another change EXPECT it kept too`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput.copy(loanTerms = savingsTerms))
        val viewModel = viewModel(id)
        viewModel.startEdit()
        viewModel.save(formOf(id).copy(name = "Первая"))
        advanceUntilIdle()
        viewModel.cancelEdit()
        viewModel.startEdit()
        val typed = formOf(id).copy(name = "Вторая")
        val terms = savingsTerms.copy(interestRatePercent = FixedDecimal.parse("12"))
        accounts.update(id, depositInput.copy(name = "Первая", loanTerms = terms))
        val expected = "Вторая" to FixedDecimal.parse("12")

        // Do
        viewModel.save(typed)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.let { it.name to it.loanTerms?.interestRatePercent }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the write fails not with a domain error EXPECT the save answered once and a message`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(depositInput)
        val broken = object : AccountRepository by accounts {
            override suspend fun update(id: AccountId, input: AccountInput) = error("broken storage")
        }
        val viewModel = viewModel(id, repo = broken)
        val results = mutableListOf<SaveResult>()
        backgroundScope.launch { viewModel.saveResults.collect { results += it } }
        val expected = listOf<SaveResult>(SaveResult.Failed()) to "Не удалось сохранить счёт"

        // Do
        viewModel.save(offBudgetForm(id))
        advanceUntilIdle()
        val actual = results.toList() to viewModel.messages.first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edit saved from the card EXPECT one step that puts it back`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput)
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!)
        viewModel.saveInCard(form.copy(name = "Новое имя"))
        advanceUntilIdle()
        val expected = "Карта USD" to "Вернули: счёт «Карта USD»"

        // Do
        undo.undoLast()
        val name = accounts.observeAccount(id).first()!!.name
        undo.undoLast()
        val actual = name to undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edit saved from the phone form EXPECT no step`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput)
        val viewModel = viewModel(id)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!)

        // Do
        viewModel.save(form.copy(name = "Новое имя"))
        advanceUntilIdle()
        val actual = undo.notice.value

        // Check
        assertNull(actual)
    }

    @Test
    fun `WHEN the budget flag of an account with operations is saved from the card EXPECT written without a dialog`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput)
        operations.create(expense(id))
        val viewModel = viewModel(id)
        val form = offBudgetForm(id)
        val expected = false

        // Do
        viewModel.saveInCard(form)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.inBudget

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account hidden from the card and taken back EXPECT it listed again`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput)
        val viewModel = viewModel(id)
        viewModel.setArchivedInCard(true)
        advanceUntilIdle()
        val expected = false

        // Do
        undo.undoLast()
        val actual = accounts.observeAccount(id).first()!!.archived

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an edit fails halfway and is saved again EXPECT the steps to put the account back whole`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput)
        var broken = true
        val flaky = object : AccountRepository by accounts {
            override suspend fun updateRateSettings(id: AccountId, rateBank: Bank?, paymentSystem: PaymentSystem?) {
                check(!broken) { "The disk is full" }
                accounts.updateRateSettings(id, rateBank, paymentSystem)
            }
        }
        val viewModel = viewModel(id, repo = flaky)
        val expected = accounts.observeAccount(id).first()!!.state()
        val form = AccountForm.of(accounts.observeAccount(id).first()!!)
            .copy(name = "Новое имя", rateBank = Bank.ARDSHINBANK, paymentChoice = PaymentChoice.Visa)
        viewModel.saveInCard(form)
        advanceUntilIdle()
        broken = false
        viewModel.saveInCard(form)
        advanceUntilIdle()

        // Do
        undo.undoLast()
        undo.undoLast()
        val actual = accounts.observeAccount(id).first()!!.state()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card is left right after the first write EXPECT all written and a step for it`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput)
        lateinit var viewModel: AccountCardViewModel
        val leaving = object : AccountRepository by accounts {
            override suspend fun update(id: AccountId, input: AccountInput) {
                accounts.update(id, input)
                viewModel.viewModelScope.cancel()
            }
        }
        viewModel = viewModel(id, repo = leaving)
        val form = AccountForm.of(accounts.observeAccount(id).first()!!).copy(name = "Новое имя", rateBank = Bank.ARDSHINBANK)
        val expected = Bank.ARDSHINBANK to "Счёт изменён"

        // Do
        viewModel.saveInCard(form)
        advanceUntilIdle()
        val actual = accounts.observeAccount(id).first()!!.rateBank to undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the card is left right after a skip EXPECT a step for it`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput)
        val rule = recurringRules.create(rentInput(id))
        lateinit var viewModel: AccountCardViewModel
        val leaving = object : RecurringOperationRepository by recurringRules {
            override suspend fun skip(id: RecurringOperationId, date: LocalDate) {
                recurringRules.skip(id, date)
                viewModel.viewModelScope.cancel()
                yield()
            }
        }
        viewModel = viewModel(id, rules = leaving)
        val expected = "Пропущено"

        // Do
        viewModel.skipInCard(OccurrenceKey(rule, today))
        advanceUntilIdle()
        val actual = undo.notice.value?.text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skip is pressed twice in the card EXPECT it written once`() = runTest(dispatcher) {
        // Prepare
        val id = accounts.create(cardUsdInput)
        val rule = recurringRules.create(rentInput(id))
        var skips = 0
        val counting = object : RecurringOperationRepository by recurringRules {
            override suspend fun skip(id: RecurringOperationId, date: LocalDate) {
                skips++
                recurringRules.skip(id, date)
            }
        }
        val viewModel = viewModel(id, rules = counting)
        val expected = 1

        // Do
        viewModel.skipInCard(OccurrenceKey(rule, today))
        viewModel.skipInCard(OccurrenceKey(rule, today))
        advanceUntilIdle()
        val actual = skips

        // Check
        assertEquals(expected, actual)
    }
}
