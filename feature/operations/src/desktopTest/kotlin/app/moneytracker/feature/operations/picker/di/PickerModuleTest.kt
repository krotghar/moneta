package app.moneytracker.feature.operations.picker.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.feature.operations.picker.CategoryAllViewModel
import app.moneytracker.feature.operations.picker.CategoryPickMode
import app.moneytracker.feature.operations.picker.PayeePickerViewModel
import app.moneytracker.feature.operations.picker.TagPickerViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class PickerModuleTest {

    @Test
    fun `WHEN picker module loaded with database EXPECT all picker view models resolve`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MoneyTrackerDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), pickerModule) }
        val koin = application.koin
        val expected = 3

        // Do
        val resolved = listOf(
            koin.get<CategoryAllViewModel> { parametersOf(CategoryPickMode.Income) },
            koin.get<PayeePickerViewModel> { parametersOf(OperationKind.EXPENSE) },
            koin.get<TagPickerViewModel> { parametersOf(emptySet<app.moneytracker.core.model.tag.TagId>()) },
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
