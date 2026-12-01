package app.moneytracker.feature.operations.feed.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.rates.di.ratesModule
import app.moneytracker.feature.operations.deletion.di.deletionModule
import app.moneytracker.feature.operations.feed.OperationsFeedViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class FeedModuleTest {

    @Test
    fun `WHEN feed module loaded with database and rates EXPECT feed view model resolves`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MoneyTrackerDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), ratesModule, deletionModule, feedModule) }
        val expected = OperationsFeedViewModel::class

        // Do
        val actual = application.koin.get<OperationsFeedViewModel>()::class
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
