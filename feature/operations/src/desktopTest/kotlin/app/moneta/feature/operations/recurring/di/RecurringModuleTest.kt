package app.moneta.feature.operations.recurring.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.operations.recurring.RecurringFormViewModel
import app.moneta.feature.operations.recurring.RecurringListViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class RecurringModuleTest {

    @Test
    fun `WHEN recurring module loaded EXPECT list and form view models resolve`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), ratesModule, recurringModule, module { single { UndoHistory() } }) }
        val koin = application.koin
        val expected = 2

        // Do
        val resolved = listOf(
            koin.get<RecurringListViewModel>(),
            koin.get<RecurringFormViewModel> { parametersOf(RecurringFormRoute()) },
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
