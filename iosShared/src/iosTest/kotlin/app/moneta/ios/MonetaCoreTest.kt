package app.moneta.ios

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.sync.client.engine.SyncStatus
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")

@OptIn(ExperimentalForeignApi::class)
class MonetaCoreTest {
    private val directory = NSTemporaryDirectory() + NSUUID().UUIDString
    private val core = MonetaCore(directory, appVersion = "1.0")

    @AfterTest
    fun tearDown() {
        core.close()
        NSFileManager.defaultManager.removeItemAtPath(directory, error = null)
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
    fun `WHEN the background syncs outside of a family EXPECT not connected`() = runTest {
        // Prepare
        val expected = SyncStatus.NotConnected

        // Do
        core.syncInBackground()
        val actual = core.sync.status.value

        // Check
        assertEquals<Any?>(expected, actual)
    }
}
