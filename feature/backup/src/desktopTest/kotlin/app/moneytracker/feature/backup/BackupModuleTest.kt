package app.moneytracker.feature.backup

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.core.database.DatabasePlatform
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.databaseModule
import app.moneytracker.core.rates.di.ratesModule
import app.moneytracker.feature.backup.di.backupModule
import app.moneytracker.feature.backup.platform.BackupPlatform
import app.moneytracker.feature.backup.platform.DesktopBackupPlatform
import app.moneytracker.feature.backup.settings.BackupViewModel
import app.moneytracker.feature.backup.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.util.Properties
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

private val inMemory = object : DatabasePlatform {
    override val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined
    override fun createDriver(): SqlDriver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
        MoneyTrackerDatabase.Schema,
    )
}

class BackupModuleTest {

    @Test
    fun `WHEN backup module started EXPECT both view models resolved`() {
        // Prepare
        val workDirectory = createTempDirectory("backup-module-test").toFile()
        val tempPlatform = module { single<BackupPlatform> { DesktopBackupPlatform(workDirectory) } }
        val app = koinApplication { modules(databaseModule(inMemory), ratesModule, backupModule, tempPlatform) }
        val expected = listOf(BackupViewModel::class, SettingsViewModel::class)

        // Do
        val actual = try {
            listOf(app.koin.get<BackupViewModel>()::class, app.koin.get<SettingsViewModel>()::class)
        } finally {
            app.close()
            workDirectory.deleteRecursively()
        }

        // Check
        assertEquals(expected, actual)
    }
}
