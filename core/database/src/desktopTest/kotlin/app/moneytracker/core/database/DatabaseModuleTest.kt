package app.moneytracker.core.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.model.repository.AccountRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class DatabaseModuleTest {

    @Test
    fun `WHEN koin application closed EXPECT database driver closed once`() {
        // Prepare
        val realDriver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
        var closeCalls = 0
        val countingDriver = object : SqlDriver by realDriver {
            override fun close() {
                closeCalls++
                realDriver.close()
            }
        }
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = countingDriver
        }
        val application = koinApplication { modules(databaseModule(platform)) }
        application.koin.get<AccountRepository>()
        val expected = 1

        // Do
        application.close()
        val actual = closeCalls

        // Check
        assertEquals(expected, actual)
    }
}
