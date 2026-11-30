package app.moneytracker.feature.backup.platform

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.moneytracker.feature.backup.model.ExportTarget
import app.moneytracker.feature.backup.model.RestoreSource
import kotlinx.coroutines.CoroutineDispatcher

interface BackupPlatform {
    val dispatcher: CoroutineDispatcher

    /** App-private directory for temporary backup files; created on first access. */
    val workDirectory: String

    /** The same path as [workDirectory], but reading it creates nothing. */
    val workDirectoryPath: String

    /** New file: removes an existing one and creates the schema via [schema] (create + user_version). */
    fun createDatabase(path: String, schema: SqlSchema<QueryResult.Value<Unit>>): SqlDriver

    /** Existing file without schema creation or migration, foreign keys off. */
    fun openDatabase(path: String): SqlDriver

    /** Fewer bytes if the file is shorter. */
    fun readPrefix(path: String, byteCount: Int): ByteArray

    fun exists(path: String): Boolean

    /** Removes path, path-wal, path-shm, path-journal; absence is not an error. */
    fun deleteDatabaseFile(path: String)

    /** Copies [fromPath] to the target; returns the resulting display file name. */
    fun writeDocument(target: ExportTarget, suggestedName: String, fromPath: String): String

    fun readDocument(source: RestoreSource, toPath: String)

    /** First [byteCount] bytes of the source without copying it; fewer if the source is shorter. */
    fun readDocumentPrefix(source: RestoreSource, byteCount: Int): ByteArray

    /** Names of files directly inside [directory]; empty if it does not exist. */
    fun listFileNames(directory: String): List<String>

    /** Content of a small text file; `null` if it does not exist. */
    fun readText(path: String): String?

    /** Replaces the content of a small text file, creating the parent directory if needed. */
    fun writeText(path: String, text: String)
}
