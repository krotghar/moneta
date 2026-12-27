package app.moneta.feature.accounts.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.core.designsystem.undo.UndoHistory
import app.moneta.core.rates.di.ratesModule
import app.moneta.feature.accounts.cashAmd
import app.moneta.feature.accounts.card.AccountCardViewModel
import app.moneta.feature.accounts.editor.AccountEditorViewModel
import app.moneta.feature.accounts.list.AccountsViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module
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
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), ratesModule, accountsModule, module { single { UndoHistory() } }) }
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
