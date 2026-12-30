package app.moneta.core.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.JournalMode
import co.touchlab.sqliter.SynchronousFlag
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask

/** The database lies in [directory], which is made when missing and kept out of the backups of the phone, as on Android. */
@OptIn(ExperimentalForeignApi::class)
class IosDatabasePlatform(private val directory: String = defaultDirectory()) : DatabasePlatform {
    override val dispatcher: CoroutineDispatcher = Dispatchers.IO

    override fun createDriver(): SqlDriver {
        prepareDirectory()
        return NativeSqliteDriver(
            schema = MonetaDatabase.Schema,
            name = "moneta.db",
            onConfiguration = { configuration ->
                configuration.copy(
                    journalMode = JournalMode.WAL,
                    extendedConfig = configuration.extendedConfig.copy(
                        foreignKeyConstraints = true,
                        basePath = directory,
                        synchronousFlag = SynchronousFlag.FULL,
                    ),
                )
            },
        )
    }

    private fun prepareDirectory() {
        val url = NSURL.fileURLWithPath(directory, isDirectory = true)
        val made = NSFileManager.defaultManager.createDirectoryAtURL(url, withIntermediateDirectories = true, attributes = null, error = null)
        check(made) { "No directory for the database" }
        check(url.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)) { "The database would go to backups" }
    }
}

private fun defaultDirectory(): String =
    NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String + "/databases"
