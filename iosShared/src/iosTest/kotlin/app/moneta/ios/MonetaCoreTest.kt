package app.moneta.ios

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.database.IosDatabasePlatform
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.ScheduleChange
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val AMD = CurrencyCode("AMD")

@OptIn(ExperimentalForeignApi::class)
class MonetaCoreTest {
    private val directory = NSTemporaryDirectory() + NSUUID().UUIDString
    private val core = MonetaCore(directory, appVersion = "1.0")

    @AfterTest
    fun tearDown() = runTest {
        core.close()
        NSFileManager.defaultManager.removeItemAtPath(directory, error = null)
        Unit
    }

    @Test
    fun `WHEN every part is asked for EXPECT the graph gives it`() {
        // Prepare
        val expected = 26

        // Do
        val actual = with(core) {
            listOf<Any>(
                accounts, operations, recurring, categories, payees, tags, allocations, goals, hiddenPatterns, settings, defaultAccount,
                today, budget, planner, analytics, rates, ratesRefresher, manualRates, currencies, amountPrefill, sync, syncScheduler,
                authors, webSignIn, connectorSignIn, problemReports,
            ).size
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an expense is written EXPECT the budget counts it`() = runTest {
        // Prepare
        val month = YearMonth(2026, 12)
        core.settings.setMainCurrency(AMD)
        core.settings.setBudgetStartMonth(month)
        val card = core.accounts.create(AccountInput("Карта", AccountType.CARD, AMD, true, false, 100_000, LocalDate(2026, 12, 1), null))
        val food = core.categories.create(CategoryInput(null, "Еда", CategoryKind.EXPENSE, false, null, null))
        val expected = -30_000L

        // Do
        core.operations.create(OperationInput(LocalDate(2026, 12, 2), OperationDetails.Expense(card, 30_000, food, null), null, emptySet()))
        val budget = (core.budget.latestMonth(month) as BudgetSnapshot.Ready).month as BudgetMonth.Active
        val actual = budget.envelopes.single { it.categoryId == food }.available.total.amountMinor

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN started EXPECT the local writers at work`() = runTest {
        // Prepare
        val deposit = core.accounts.create(AccountInput("Вклад", AccountType.DEPOSIT, AMD, false, false, 0, LocalDate(2026, 12, 1), null))
        core.accounts.updatePlanning(deposit, AccountGoal(500_000, null), null)
        val expected = listOf<Long?>(500_000)

        // Do
        core.start()
        val actual = core.goals.observeGoals().first { it.isNotEmpty() }.map { it.targetMinor }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a kept payment turns out posted by its rule EXPECT it no longer waits`() = runTest {
        // Prepare
        val past = LocalDate(2026, 12, 1)
        val card = core.accounts.create(AccountInput("Карта", AccountType.CARD, AMD, true, false, 0, past, null))
        val details = OperationDetails.Expense(card, 1_000, null, null)
        val monthly = RecurrenceRule(past, null, PeriodUnit.MONTH, 1)
        val rent = core.recurring.create(RecurringOperationInput(details, "аренда", monthly))
        core.recurring.update(rent, RecurringOperationInput(details, "аренда", monthly.copy(monthDay = 5), LocalDate(2026, 12, 9)), keepWaiting = listOf(past))
        val kept = ScheduleChange.keptId(rent, past)
        core.recurring.post(rent, past, OperationInput(past, details, null, emptySet()))
        val before = core.recurring.observeRecurringOperations().first().map { it.id }.toSet()
        val expected = setOf(rent, kept) to setOf(rent)

        // Do
        core.start()
        val actual = before to core.recurring.observeRecurringOperations().first { it.size == 1 }.map { it.id }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    /** An old goal of an account is moved by the local writer, so it shows whether the work goes on. */
    private suspend fun oldGoal() {
        val deposit = core.accounts.create(AccountInput("Вклад", AccountType.DEPOSIT, AMD, false, false, 0, LocalDate(2026, 12, 1), null))
        core.accounts.updatePlanning(deposit, AccountGoal(500_000, null), null)
    }

    @Test
    fun `WHEN started and parked in a hurry EXPECT every parking over and no work left behind`() = runTest {
        // Prepare
        val ends = List(20) { CompletableDeferred<Unit>() }
        val expected = 0

        // Do
        ends.forEach { end ->
            core.start()
            core.park { end.complete(Unit) }
        }
        ends.awaitAll()
        oldGoal()
        withContext(Dispatchers.Default) { delay(700) }
        val actual = core.goals.observeGoals().first().size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN started after a parking cut short EXPECT the work goes on`() = runTest {
        // Prepare
        core.start()
        core.park { }.cancel()
        oldGoal()
        val expected = 1

        // Do
        core.start()
        val actual = core.goals.observeGoals().first { it.isNotEmpty() }.size

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the background is cancelled at once EXPECT the end reported`() = runTest {
        // Prepare
        val ended = CompletableDeferred<Boolean>()
        val expected = true

        // Do
        core.syncInBackground { ended.complete(it) }.cancel()
        val actual = ended.await()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the background syncs outside of a family EXPECT the end reported`() = runTest {
        // Prepare
        val ended = CompletableDeferred<Boolean>()
        val expected = true

        // Do
        core.syncInBackground { ended.complete(it) }
        val actual = ended.await()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the database is of a newer app EXPECT opening reports it`() = runTest {
        // Prepare
        val newer = "$directory-newer"
        val driver = IosDatabasePlatform(newer).createDriver()
        driver.execute(null, "PRAGMA user_version = 1000", 0)
        driver.close()
        val other = MonetaCore(newer, appVersion = "1.0")

        // Do
        val actual = assertFailsWith<IllegalStateException> { other.open() }
        NSFileManager.defaultManager.removeItemAtPath(newer, error = null)

        // Check
        assertEquals(true, actual.message?.contains("newer"), actual.message)
    }
}
