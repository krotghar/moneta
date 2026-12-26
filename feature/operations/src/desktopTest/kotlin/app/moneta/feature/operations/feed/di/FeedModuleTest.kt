package app.moneta.feature.operations.feed.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.rates.di.ratesModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.feature.operations.deletion.di.deletionModule
import app.moneta.feature.operations.di.operationsModule
import app.moneta.feature.operations.table.OperationEdits
import app.moneta.feature.operations.table.OperationsTableViewModel
import app.moneta.feature.operations.feed.OperationsFeedViewModel
import app.moneta.feature.operations.feed.SyncButtonViewModel
import app.moneta.feature.operations.uncategorized.UncategorizedViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class FeedModuleTest {

    @Test
    fun `WHEN feed module loaded with database and rates EXPECT feed view model resolves`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val budget = module {
            single {
                BudgetService(
                    settings = get(), accounts = get(), categories = get(), operations = get(), budget = get(), rates = get(),
                    expectedRecurring = PlannerExpectedRecurring(get(), get()), recurringPlanner = get(), today = get(),
                    computeDispatcher = platform.dispatcher,
                )
            }
        }
        val application = koinApplication { modules(databaseModule(platform), ratesModule, deletionModule, budget, feedModule) }
        val expected = OperationsFeedViewModel::class

        // Do
        val actual = application.koin.get<OperationsFeedViewModel>()::class
        application.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN feed module loaded without sync control EXPECT sync button view model resolves`() {
        // Prepare
        val application = koinApplication { modules(feedModule) }
        val expected = SyncButtonViewModel::class

        // Do
        val actual = application.koin.get<SyncButtonViewModel>()::class
        application.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN feed module loaded with the budget EXPECT uncategorized view model resolves`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val budget = module {
            single {
                BudgetService(
                    settings = get(), accounts = get(), categories = get(), operations = get(), budget = get(), rates = get(),
                    expectedRecurring = PlannerExpectedRecurring(get(), get()), recurringPlanner = get(), today = get(),
                    computeDispatcher = platform.dispatcher,
                )
            }
        }
        val application = koinApplication { modules(databaseModule(platform), ratesModule, deletionModule, budget, feedModule) }
        val expected = UncategorizedViewModel::class

        // Do
        val actual = application.koin.get<UncategorizedViewModel>()::class
        application.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN section modules loaded without sync EXPECT the table view model and the edits resolve`() {
        // Prepare
        Dispatchers.setMain(StandardTestDispatcher())
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val shell = module {
            single { UndoHistory() }
            single {
                BudgetService(
                    settings = get(), accounts = get(), categories = get(), operations = get(), budget = get(), rates = get(),
                    expectedRecurring = PlannerExpectedRecurring(get(), get()), recurringPlanner = get(), today = get(),
                    computeDispatcher = platform.dispatcher,
                )
            }
        }
        val application = koinApplication { modules(databaseModule(platform), ratesModule, operationsModule, shell) }
        val expected = OperationsTableViewModel::class to OperationEdits::class

        // Do
        val actual = application.koin.get<OperationsTableViewModel>()::class to application.koin.get<OperationEdits>()::class
        application.close()
        Dispatchers.resetMain()

        // Check
        assertEquals(expected, actual)
    }
}
