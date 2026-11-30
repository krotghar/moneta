package app.moneytracker.feature.backup.platform

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import app.cash.sqldelight.db.AfterVersion
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import app.moneytracker.feature.backup.internal.SqliteHeader
import app.moneytracker.feature.backup.model.ExportTarget
import app.moneytracker.feature.backup.model.RestoreSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile

class AndroidBackupPlatform(private val context: Context) : BackupPlatform {
    override val dispatcher: CoroutineDispatcher = Dispatchers.IO

    override val workDirectory: String
        get() = File(context.noBackupFilesDir, "backup").apply { mkdirs() }.absolutePath

    override val workDirectoryPath: String
        get() = File(context.noBackupFilesDir, "backup").absolutePath

    override fun createDatabase(path: String, schema: SqlSchema<QueryResult.Value<Unit>>): SqlDriver {
        deleteDatabaseFile(path)
        return AndroidSqliteDriver(schema = schema, context = context, name = path)
    }

    override fun openDatabase(path: String): SqlDriver {
        val version = SqliteHeader.parse(readPrefix(path, SqliteHeader.SIZE))?.userVersion
        check(version != null && version > 0) { "Not a versioned SQLite database" }
        val passthrough = object : SqlSchema<QueryResult.Value<Unit>> {
            override val version: Long = version

            override fun create(driver: SqlDriver): QueryResult.Value<Unit> =
                throw IllegalStateException("Unexpected create")

            override fun migrate(
                driver: SqlDriver,
                oldVersion: Long,
                newVersion: Long,
                vararg callbacks: AfterVersion,
            ): QueryResult.Value<Unit> = throw IllegalStateException("Unexpected migrate")
        }
        return AndroidSqliteDriver(
            schema = passthrough,
            context = context,
            name = path,
            callback = AndroidSqliteDriver.Callback(passthrough),
        )
    }

    override fun readPrefix(path: String, byteCount: Int): ByteArray = RandomAccessFile(path, "r").use { file ->
        val buffer = ByteArray(byteCount)
        var read = 0
        while (read < byteCount) {
            val n = file.read(buffer, read, byteCount - read)
            if (n < 0) break
            read += n
        }
        buffer.copyOf(read)
    }

    override fun exists(path: String): Boolean = File(path).exists()

    override fun deleteDatabaseFile(path: String) {
        listOf(path, "$path-wal", "$path-shm", "$path-journal").forEach { File(it).delete() }
    }

    override fun writeDocument(target: ExportTarget, suggestedName: String, fromPath: String): String {
        require(target is ExportTarget.Document) { "Directory export is not supported on Android" }
        val uri = Uri.parse(target.location)
        try {
            val output = openForWriting(uri) ?: throw IOException("Cannot open output stream")
            output.use { out -> File(fromPath).inputStream().use { it.copyTo(out) } }
        } catch (e: Throwable) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            throw e
        }
        return displayName(uri) ?: suggestedName
    }

    private fun openForWriting(uri: Uri): OutputStream? = try {
        context.contentResolver.openOutputStream(uri, "wt")
    } catch (e: FileNotFoundException) {
        context.contentResolver.openOutputStream(uri, "w")
    } catch (e: IllegalArgumentException) {
        context.contentResolver.openOutputStream(uri, "w")
    }

    override fun readDocument(source: RestoreSource, toPath: String) {
        val input = context.contentResolver.openInputStream(Uri.parse(source.location))
            ?: throw IOException("Cannot open input stream")
        File(toPath).absoluteFile.parentFile?.mkdirs()
        input.use { stream -> FileOutputStream(toPath).use { stream.copyTo(it) } }
    }

    override fun readDocumentPrefix(source: RestoreSource, byteCount: Int): ByteArray {
        val input = context.contentResolver.openInputStream(Uri.parse(source.location))
            ?: throw IOException("Cannot open input stream")
        return input.use { stream ->
            val buffer = ByteArray(byteCount)
            var read = 0
            while (read < byteCount) {
                val n = stream.read(buffer, read, byteCount - read)
                if (n < 0) break
                read += n
            }
            buffer.copyOf(read)
        }
    }

    override fun listFileNames(directory: String): List<String> = File(directory).list()?.toList().orEmpty()

    override fun readText(path: String): String? = File(path).takeIf { it.exists() }?.readText()

    override fun writeText(path: String, text: String) {
        File(path).absoluteFile.parentFile?.mkdirs()
        File(path).writeText(text)
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}

