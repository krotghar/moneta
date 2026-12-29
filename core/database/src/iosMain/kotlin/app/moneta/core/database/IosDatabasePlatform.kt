package app.moneta.core.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.JournalMode
import co.touchlab.sqliter.SynchronousFlag
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

/** The database lies in [directory], an existing one; by default in `Application Support/databases`. */
class IosDatabasePlatform(private val directory: String? = null) : DatabasePlatform {
    override val dispatcher: CoroutineDispatcher = Dispatchers.IO

    override fun createDriver(): SqlDriver = NativeSqliteDriver(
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
