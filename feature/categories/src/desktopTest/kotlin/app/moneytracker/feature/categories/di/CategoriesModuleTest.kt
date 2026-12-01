package app.moneytracker.feature.categories.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.feature.categories.logic.CategorySegment
import app.moneytracker.feature.categories.state.CategoriesViewModel
import app.moneytracker.feature.categories.state.CategoryEditorViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class CategoriesModuleTest {

    @Test
    fun `WHEN categories module loaded with database EXPECT both view models resolve`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MoneyTrackerDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), categoriesModule) }
        val koin = application.koin
        val expected = 2

        // Do
        val resolved = listOf(
            koin.get<CategoriesViewModel> { parametersOf(CategorySegment.Tags) },
            koin.get<CategoryEditorViewModel> { parametersOf(null, null, null) },
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
