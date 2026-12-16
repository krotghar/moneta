package app.moneta.core.database

import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.repository.AccountRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class DatabaseModuleTest {

    @Test
    fun `WHEN koin application closed EXPECT database driver closed once`() {
        // Prepare
        val realDriver = newTestDriver()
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
