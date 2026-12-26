package app.moneta.core.budget

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val november = YearMonth(2026, 11)
private val december = YearMonth(2026, 12)
private val october = YearMonth(2026, 10)
private val monthlyFrom18 = RuleDates(LocalDate(2026, 11, 18))
private val monthlyFrom25 = RuleDates(LocalDate(2026, 11, 25))
private val rentInput = CategoryInput(null, "Rent", CategoryKind.EXPENSE, false, null, null)

private var accountCounter = 0

private fun accountInput(inBudget: Boolean) = AccountInput(
    "Account ${accountCounter++}", AccountType.CARD, AMD, inBudget = inBudget, archived = false,
    startBalanceMinor = 0, startDate = LocalDate(2026, 1, 1), loanTerms = null,
)

private class RuleDates(val start: LocalDate) {
    fun rule() = RecurrenceRule(start, null, PeriodUnit.MONTH, 1)
}

class PlannerExpectedRecurringTest {
    private val dispatcher = StandardTestDispatcher()
    private val platform = object : DatabasePlatform {
        override val dispatcher: CoroutineDispatcher = StandardTestDispatcher(this@PlannerExpectedRecurringTest.dispatcher.scheduler)
        override fun createDriver(): SqlDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MonetaDatabase.Schema,
        )
    }
    private val application = koinApplication { modules(databaseModule(platform)) }
    private val accounts = application.koin.get<AccountRepository>()
    private val categories = application.koin.get<CategoryRepository>()
    private val recurring = application.koin.get<RecurringOperationRepository>()
    private val currentDay = MutableStateFlow(LocalDate(2026, 11, 20))
    private val source = PlannerExpectedRecurring(RecurringPlanner(recurring, { currentDay }), accounts)

    @AfterTest
    fun tearDown() {
        application.close()
    }

    @Test
    fun `WHEN expense rule is on a budget account EXPECT expected in its category`() = runTest(dispatcher) {
        // Prepare
        val rent = categories.create(rentInput)
        val card = accounts.create(accountInput(inBudget = true))
        val id = recurring.create(
            RecurringOperationInput(OperationDetails.Expense(card, 12_000, rent, null), null, monthlyFrom25.rule()),
        )
        val expected = listOf(ExpectedRecurring(id, rent, LocalDate(2026, 11, 25), Money(12_000, AMD)))

        // Do
        val actual = source.observeExpected(november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule has no category EXPECT it is expected as uncategorized`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(accountInput(inBudget = true))
        recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 12_000, null, null), null, monthlyFrom25.rule()))
        val expected = listOf(CategoryId.UNCATEGORIZED)

        // Do
        val actual = source.observeExpected(november).first().map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule transfers from a budget account to a tracking one EXPECT it is expected`() = runTest(dispatcher) {
        // Prepare
        val rent = categories.create(rentInput)
        val card = accounts.create(accountInput(inBudget = true))
        val deposit = accounts.create(accountInput(inBudget = false))
        recurring.create(
            RecurringOperationInput(OperationDetails.Transfer(card, 50_000, deposit, 50_000, rent), null, monthlyFrom25.rule()),
        )
        val expected = listOf(Money(50_000, AMD))

        // Do
        val actual = source.observeExpected(november).first().map { it.amount }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule transfers to a tracking account without category EXPECT nothing is expected`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(accountInput(inBudget = true))
        val deposit = accounts.create(accountInput(inBudget = false))
        recurring.create(
            RecurringOperationInput(OperationDetails.Transfer(card, 50_000, deposit, 50_000, null), null, monthlyFrom25.rule()),
        )
        val expected = emptyList<ExpectedRecurring>()

        // Do
        val actual = source.observeExpected(november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule repays a loan without category EXPECT it is expected as uncategorized`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(accountInput(inBudget = true))
        val loan = accounts.create(accountInput(inBudget = false).copy(type = AccountType.LOAN))
        recurring.create(
            RecurringOperationInput(OperationDetails.Transfer(card, 50_000, loan, 50_000, null), null, monthlyFrom25.rule()),
        )
        val expected = listOf(CategoryId.UNCATEGORIZED)

        // Do
        val actual = source.observeExpected(november).first().map { it.categoryId }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule transfers between budget accounts EXPECT nothing is expected`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(accountInput(inBudget = true))
        val cash = accounts.create(accountInput(inBudget = true))
        recurring.create(
            RecurringOperationInput(OperationDetails.Transfer(card, 50_000, cash, 50_000, null), null, monthlyFrom25.rule()),
        )
        val expected = emptyList<ExpectedRecurring>()

        // Do
        val actual = source.observeExpected(november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rule is on an account outside the budget EXPECT nothing is expected`() = runTest(dispatcher) {
        // Prepare
        val deposit = accounts.create(accountInput(inBudget = false))
        recurring.create(RecurringOperationInput(OperationDetails.Expense(deposit, 12_000, null, null), null, monthlyFrom25.rule()))
        val expected = emptyList<ExpectedRecurring>()

        // Do
        val actual = source.observeExpected(november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is skipped EXPECT it is not expected`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(accountInput(inBudget = true))
        val id = recurring.create(
            RecurringOperationInput(OperationDetails.Expense(card, 12_000, null, null), null, monthlyFrom25.rule()),
        )
        recurring.skip(id, LocalDate(2026, 11, 25))
        val expected = emptyList<ExpectedRecurring>()

        // Do
        val actual = source.observeExpected(november).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN occurrence is overdue EXPECT it is shown in the current month only`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(accountInput(inBudget = true))
        val id = recurring.create(
            RecurringOperationInput(OperationDetails.Expense(card, 12_000, null, null), null, monthlyFrom18.rule()),
        )
        val overdue = ExpectedRecurring(id, CategoryId.UNCATEGORIZED, LocalDate(2026, 11, 18), Money(12_000, AMD))
        val expected = Triple(listOf(overdue), emptyList<ExpectedRecurring>(), emptyList<ExpectedRecurring>())

        // Do
        currentDay.value = LocalDate(2026, 11, 20)
        val actual = Triple(
            source.observeExpected(november).first(),
            source.observeExpected(october).first(),
            source.observeExpected(december).first().filter { it.date < december.firstDay },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN month is the next one EXPECT only occurrences dated in it`() = runTest(dispatcher) {
        // Prepare
        val card = accounts.create(accountInput(inBudget = true))
        recurring.create(RecurringOperationInput(OperationDetails.Expense(card, 12_000, null, null), null, monthlyFrom18.rule()))
        val expected = listOf(LocalDate(2026, 12, 18))

        // Do
        val actual = source.observeExpected(december).first().map { it.date }

        // Check
        assertEquals(expected, actual)
    }
}
