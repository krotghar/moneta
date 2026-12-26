package app.moneta.feature.budget.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.budget.BudgetService
import app.moneta.core.budget.ExpectedRecurringSource
import app.moneta.core.budget.PlannerExpectedRecurring
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.EnvelopeRelease
import app.moneta.feature.budget.state.AllocateViewModel
import app.moneta.feature.budget.state.BudgetTableViewModel
import app.moneta.feature.budget.state.BudgetViewModel
import app.moneta.feature.budget.state.EnvelopeViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.datetime.YearMonth
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

private val october = YearMonth(2026, 10)

class BudgetModuleTest {

    @Test
    fun `WHEN budget module loaded with database EXPECT all view models resolve`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), budgetModule) }
        val koin = application.koin
        val expected = 4

        // Do
        val resolved = listOf(
            koin.get<BudgetViewModel> { parametersOf(october) },
            koin.get<AllocateViewModel> { parametersOf(october) },
            koin.get<BudgetTableViewModel>(),
            koin.get<EnvelopeViewModel> { parametersOf(CategoryId.UNCATEGORIZED, october) },
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget module loaded EXPECT expected recurring source is the planner one`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), budgetModule) }
        val expected = PlannerExpectedRecurring::class

        // Do
        val actual = application.koin.get<ExpectedRecurringSource>()::class
        application.close()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN budget module loaded EXPECT envelope release is the budget service`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), budgetModule) }
        val expected = BudgetService::class

        // Do
        val actual = application.koin.get<EnvelopeRelease>()::class
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
