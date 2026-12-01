package app.moneytracker.feature.accounts.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.rates.di.ratesModule
import app.moneytracker.feature.accounts.cashAmd
import app.moneytracker.feature.accounts.card.AccountCardViewModel
import app.moneytracker.feature.accounts.editor.AccountEditorViewModel
import app.moneytracker.feature.accounts.list.AccountsViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class AccountsModuleTest {

    @Test
    fun `WHEN accounts module loaded with database and rates EXPECT all view models resolve`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MoneyTrackerDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), ratesModule, accountsModule) }
        val koin = application.koin
        val expected = 3

        // Do
        val resolved = listOf(
            koin.get<AccountsViewModel>(),
            koin.get<AccountCardViewModel> { parametersOf(cashAmd.id) },
            koin.get<AccountEditorViewModel>(),
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
