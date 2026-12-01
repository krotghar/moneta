package app.moneytracker.feature.budget.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.feature.budget.state.AllocateViewModel
import app.moneytracker.feature.budget.state.BudgetViewModel
import app.moneytracker.feature.budget.state.EnvelopeViewModel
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
                MoneyTrackerDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), budgetModule) }
        val koin = application.koin
        val expected = 3

        // Do
        val resolved = listOf(
            koin.get<BudgetViewModel> { parametersOf(october) },
            koin.get<AllocateViewModel> { parametersOf(october) },
            koin.get<EnvelopeViewModel> { parametersOf(CategoryId.UNCATEGORIZED, october) },
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
