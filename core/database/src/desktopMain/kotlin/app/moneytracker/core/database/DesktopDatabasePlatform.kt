package app.moneytracker.core.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.util.Properties

class DesktopDatabasePlatform(private val databaseFile: File) : DatabasePlatform {
    override val dispatcher: CoroutineDispatcher = Dispatchers.IO

    override fun createDriver(): SqlDriver {
        databaseFile.parentFile?.mkdirs()
        return JdbcSqliteDriver(
            "jdbc:sqlite:${databaseFile.absolutePath}",
            Properties().apply { put("foreign_keys", "true") },
            MoneyTrackerDatabase.Schema,
        )
    }
}
