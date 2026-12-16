package app.moneta.feature.backup.platform

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.RestoreSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** The browser keeps only the small text files (theme, colors) in `localStorage`; it has no backup files. */
internal class WebBackupPlatform : BackupPlatform {
    override val dispatcher: CoroutineDispatcher = Dispatchers.Default
    override val workDirectory: String = WORK_DIRECTORY
    override val workDirectoryPath: String = WORK_DIRECTORY

    override fun createDatabase(path: String, schema: SqlSchema<QueryResult.Value<Unit>>): SqlDriver = unsupported()
    override fun openDatabase(path: String): SqlDriver = unsupported()
    override fun readPrefix(path: String, byteCount: Int): ByteArray = unsupported()
    override fun exists(path: String): Boolean = false
    override fun deleteDatabaseFile(path: String) = Unit
    override fun writeDocument(target: ExportTarget, suggestedName: String, fromPath: String): String = unsupported()
    override fun readDocument(source: RestoreSource, toPath: String) = unsupported()
    override fun readDocumentPrefix(source: RestoreSource, byteCount: Int): ByteArray = unsupported()
    override fun listFileNames(directory: String): List<String> = emptyList()
    override fun readText(path: String): String? = storageGet(KEY_PREFIX + path)
    override fun writeText(path: String, text: String) = storageSet(KEY_PREFIX + path, text)

    private fun unsupported(): Nothing = error("No backup files in the browser")

    private companion object {
        const val WORK_DIRECTORY = "backup"
        const val KEY_PREFIX = "moneta/"
    }
}

private fun storageGet(key: String): String? = js("localStorage.getItem(key)")
private fun storageSet(key: String, value: String): Unit = js("{ localStorage.setItem(key, value); }")
