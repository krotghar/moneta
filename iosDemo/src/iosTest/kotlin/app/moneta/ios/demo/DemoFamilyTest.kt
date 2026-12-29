package app.moneta.ios.demo

import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.IosDatabasePlatform
import app.moneta.core.database.databaseModule
import app.moneta.core.model.common.TodaySource
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.operation.OperationDetails
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import org.koin.core.Koin
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals

private val lateDay = LocalDate(2026, 12, 29)
private val firstOfMonth = LocalDate(2027, 1, 1)

@OptIn(ExperimentalForeignApi::class)
class DemoFamilyTest {
    private suspend fun <T> withFamily(today: LocalDate, block: suspend (Koin) -> T): T {
        val directory = NSTemporaryDirectory() + NSUUID().UUIDString
        val application = koinApplication {
            modules(databaseModule(IosDatabasePlatform(directory)), module { single<TodaySource> { TodaySource { flowOf(today) } } })
        }
        try {
            with(application.koin) { DemoFamily(get(), get(), get(), get(), get(), get(), get(), get(), get(), get()).fill(today) }
            return block(application.koin)
        } finally {
            application.close()
            NSFileManager.defaultManager.removeItemAtPath(directory, error = null)
        }
    }

    /** What a screen shows of the family: everything but the ids. */
    private suspend fun shown(koin: Koin): List<String> {
        val payees = koin.get<PayeeRepository>().observePayees().first().associate { it.id to it.name }
        val categories = koin.get<CategoryRepository>().observeCategories().first()
        val names = categories.associate { it.id to it.name }
        val feed = koin.get<OperationRepository>().observeOperations().first().map { operation ->
            val expense = operation.details as? OperationDetails.Expense
            "${operation.date} ${operation.details.kind} ${expense?.amountMinor} ${names[expense?.categoryId]} ${payees[expense?.payeeId]} ${operation.comment} ${operation.tagIds.size}"
        }
        val waiting = koin.get<RecurringPlanner>().observeAwaiting().first().map { "${it.date} ${it.rule.comment}" }
        return feed + names.values + payees.values + waiting
    }

    @Test
    fun `WHEN filled twice for one day EXPECT the same feed and directories`() = runTest {
        // Prepare
        val expected = withFamily(lateDay, ::shown)

        // Do
        val actual = withFamily(lateDay, ::shown)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filled EXPECT 5000 operations up to today and today not empty`() = runTest {
        // Prepare
        // On the 29th the payment of the loan waits too.
        val expected = listOf(Triple(DEMO_OPERATIONS, lateDay, 3), Triple(DEMO_OPERATIONS, firstOfMonth, 2))

        // Do
        val actual = listOf(lateDay, firstOfMonth).map { today ->
            withFamily(today) { koin ->
                val dates = koin.get<OperationRepository>().observeOperations().first().map { it.date }
                Triple(dates.size, dates.max(), koin.get<RecurringPlanner>().observeAwaiting().first().size)
            }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN filled EXPECT money to assign and only cafes and the uncategorized overspent and only the loan below zero`() = runTest {
        // Prepare
        val expected = Triple(true, setOf("Кафе", "Uncategorized"), setOf("Кредит на машину"))

        // Do
        val actual = withFamily(lateDay) { koin ->
            val planner = koin.get<RecurringPlanner>()
            val service = with(koin) {
                BudgetService(get(), get(), get(), get(), get(), get(), PlannerExpectedRecurring(planner, get()), planner, get(), computeDispatcher = Dispatchers.Default)
            }
            val month = (service.latestMonth(YearMonth(2026, 12)) as BudgetSnapshot.Ready).month as BudgetMonth.Active
            val names = koin.get<CategoryRepository>().observeCategories().first().associate { it.id to it.name }
            val overspent = month.envelopes.filter { it.available.total.amountMinor < 0 }.map { names[it.categoryId] }.toSet()
            val accounts = koin.get<AccountRepository>().observeAccounts(includeArchived = true).first().associate { it.id to it.name }
            val below = koin.get<AccountRepository>().observeBalances(lateDay).first().filter { it.balance.amountMinor < 0 }.map { accounts[it.accountId] }.toSet()
            Triple(month.free.total.amountMinor > 0, overspent, below)
        }

        // Check
        assertEquals(expected, actual)
    }
}
