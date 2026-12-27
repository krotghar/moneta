package app.moneta.feature.categories.di

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneta.core.database.DatabasePlatform
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.databaseModule
import app.moneta.feature.categories.logic.CategorySegment
import app.moneta.feature.categories.state.CategoriesViewModel
import app.moneta.feature.categories.state.CategoryEditorViewModel
import app.moneta.feature.categories.state.DirectoryViewModel
import app.moneta.feature.categories.state.PayeeTableViewModel
import app.moneta.feature.categories.state.PayeesViewModel
import app.moneta.feature.categories.state.TagEditorViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class CategoriesModuleTest {

    @Test
    fun `WHEN categories module loaded with database EXPECT every view model resolves`() {
        // Prepare
        val platform = object : DatabasePlatform {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher()
            override fun createDriver(): SqlDriver = JdbcSqliteDriver(
                JdbcSqliteDriver.IN_MEMORY,
                Properties().apply { put("foreign_keys", "true") },
                MonetaDatabase.Schema,
            )
        }
        val application = koinApplication { modules(databaseModule(platform), categoriesModule) }
        val koin = application.koin
        val expected = 6

        // Do
        val resolved = listOf(
            koin.get<CategoriesViewModel> { parametersOf(CategorySegment.Tags) },
            koin.get<CategoryEditorViewModel> { parametersOf(null, null, null) },
            koin.get<PayeesViewModel>(),
            koin.get<TagEditorViewModel> { parametersOf(null) },
            koin.get<DirectoryViewModel>(),
            koin.get<PayeeTableViewModel>(),
        )
        val actual = resolved.size
        application.close()

        // Check
        assertEquals(expected, actual)
    }
}
