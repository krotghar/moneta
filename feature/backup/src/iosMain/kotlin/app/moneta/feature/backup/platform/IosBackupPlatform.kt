package app.moneta.feature.backup.platform

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.cash.sqldelight.driver.native.wrapConnection
import app.moneta.feature.backup.internal.SqliteHeader
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.RestoreSource
import co.touchlab.sqliter.DatabaseConfiguration
import co.touchlab.sqliter.JournalMode
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.closeFile
import platform.Foundation.create
import platform.Foundation.fileHandleForReadingAtPath
import platform.Foundation.readDataOfLength
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.memcpy
import kotlin.uuid.Uuid

/**
 * Files of the backup on iOS; [directory] is the app's own, kept out of the backups of the phone: it holds whole copies of the data.
 * The places the user chooses come as paths: the native shell keeps the right to them while they are in use.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class IosBackupPlatform(private val directory: String, override val dispatcher: CoroutineDispatcher = Dispatchers.IO) : BackupPlatform {
    private val files = NSFileManager.defaultManager

    override val workDirectory: String
        get() = directory.also {
            makeDirectory(it)
            NSURL.fileURLWithPath(it, isDirectory = true).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        }

    override val workDirectoryPath: String get() = directory

    override fun createDatabase(path: String, schema: SqlSchema<QueryResult.Value<Unit>>): SqlDriver {
        deleteDatabaseFile(path)
        makeDirectory(parentOf(path))
        val empty = configuration(path, schema.version.toInt())
        return NativeSqliteDriver(empty.copy(create = { connection -> wrapConnection(connection) { schema.create(it) } }))
    }

    override fun openDatabase(path: String): SqlDriver {
        check(exists(path)) { "No database" }
        // SQLiter migrates a database of another version than asked for: it is asked for its own.
        val version = checkNotNull(SqliteHeader.parse(readPrefix(path, SqliteHeader.SIZE))) { "Not a database" }.userVersion
        return NativeSqliteDriver(configuration(path, version.toInt()))
    }

    /** One file without a WAL beside it: it is copied as a file. */
    private fun configuration(path: String, version: Int) = DatabaseConfiguration(
        name = path.substringAfterLast('/'),
        version = version,
        create = {},
        upgrade = { _, _, _ -> },
        journalMode = JournalMode.DELETE,
        extendedConfig = DatabaseConfiguration.Extended(foreignKeyConstraints = false, basePath = parentOf(path)),
    )

    override fun readPrefix(path: String, byteCount: Int): ByteArray {
        val file = NSFileHandle.fileHandleForReadingAtPath(path) ?: error("Not readable")
        return try {
            file.readDataOfLength(byteCount.toULong()).toBytes()
        } finally {
            file.closeFile()
        }
    }

    override fun exists(path: String): Boolean = files.fileExistsAtPath(path)

    override fun deleteDatabaseFile(path: String) {
        listOf(path, "$path-wal", "$path-shm", "$path-journal").forEach { files.removeItemAtPath(it, error = null) }
    }

    override fun writeDocument(target: ExportTarget, suggestedName: String, fromPath: String): String {
        val place = when (target) {
            is ExportTarget.Document -> target.location
            is ExportTarget.Directory -> freeName(target.path.trimEnd('/'), suggestedName)
        }
        // Beside the target first: a copy cut short must not look like a whole one.
        val temporary = "${parentOf(place)}/.${place.substringAfterLast('/')}.tmp-${Uuid.random()}"
        try {
            checked { files.copyItemAtPath(fromPath, temporary, it) }
            if (target is ExportTarget.Document && exists(place)) checked { files.removeItemAtPath(place, it) }
            checked { files.moveItemAtPath(temporary, place, it) }
        } finally {
            files.removeItemAtPath(temporary, error = null)
        }
        return place.substringAfterLast('/')
    }

    private fun freeName(directory: String, name: String): String {
        val base = name.substringBeforeLast('.')
        val extension = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        return generateSequence(1) { it + 1 }
            .map { "$directory/$base${if (it == 1) "" else "-$it"}$extension" }
            .first { !exists(it) }
    }

    override fun readDocument(source: RestoreSource, toPath: String) {
        makeDirectory(parentOf(toPath))
        files.removeItemAtPath(toPath, error = null)
        checked { files.copyItemAtPath(source.location, toPath, it) }
    }

    override fun readDocumentPrefix(source: RestoreSource, byteCount: Int): ByteArray = readPrefix(source.location, byteCount)

    override fun listFileNames(directory: String): List<String> =
        files.contentsOfDirectoryAtPath(directory, error = null).orEmpty().map { it as String }

    override fun readText(path: String): String? =
        if (exists(path)) NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null) as String? else null

    override fun writeText(path: String, text: String) {
        makeDirectory(parentOf(path))
        checked { NSString.create(string = text).writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = it) }
    }

    private fun makeDirectory(path: String) = checked { files.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = it) }

    private fun checked(action: (CPointer<ObjCObjectVar<NSError?>>) -> Boolean) = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        check(action(error.ptr)) { error.value?.localizedDescription ?: "File error" }
    }

    private fun parentOf(path: String): String = path.substringBeforeLast('/')
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toBytes(): ByteArray = ByteArray(length.toInt()).also { array ->
    if (array.isNotEmpty()) array.usePinned { memcpy(it.addressOf(0), bytes, length) }
}
