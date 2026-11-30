package app.moneytracker.feature.backup.platform

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.moneytracker.feature.backup.model.ExportTarget
import app.moneytracker.feature.backup.model.RestoreSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import kotlin.uuid.Uuid

class DesktopBackupPlatform(
    private val directory: File,
    override val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BackupPlatform {
    override val workDirectory: String
        get() = directory.apply { mkdirs() }.absolutePath

    override val workDirectoryPath: String
        get() = directory.absolutePath

    override fun createDatabase(path: String, schema: SqlSchema<QueryResult.Value<Unit>>): SqlDriver {
        deleteDatabaseFile(path)
        File(path).absoluteFile.parentFile?.mkdirs()
        return JdbcSqliteDriver("jdbc:sqlite:$path", Properties(), schema)
    }

    override fun openDatabase(path: String): SqlDriver = JdbcSqliteDriver("jdbc:sqlite:$path", Properties())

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

    override fun writeDocument(target: ExportTarget, suggestedName: String, fromPath: String): String =
        when (target) {
            is ExportTarget.Directory -> {
                val dir = File(target.path).apply { mkdirs() }
                val base = suggestedName.substringBeforeLast('.')
                val extension = suggestedName.substringAfterLast('.', "")
                    .let { if (it.isEmpty()) "" else ".$it" }
                var candidate = File(dir, suggestedName)
                var counter = 2
                while (candidate.exists()) {
                    candidate = File(dir, "$base-$counter$extension")
                    counter++
                }
                writeAtomically(File(fromPath), candidate)
                candidate.name
            }
            is ExportTarget.Document -> {
                val file = File(target.location)
                file.absoluteFile.parentFile?.mkdirs()
                writeAtomically(File(fromPath), file)
                file.name
            }
        }

    private fun writeAtomically(from: File, target: File) {
        val temporary = File(target.absoluteFile.parentFile, ".${target.name}.tmp-${Uuid.random()}")
        try {
            from.copyTo(temporary)
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }

    override fun readDocument(source: RestoreSource, toPath: String) {
        File(toPath).absoluteFile.parentFile?.mkdirs()
        File(source.location).copyTo(File(toPath), overwrite = true)
    }

    override fun readDocumentPrefix(source: RestoreSource, byteCount: Int): ByteArray =
        readPrefix(source.location, byteCount)

    override fun listFileNames(directory: String): List<String> =
        File(directory).list()?.toList().orEmpty()

    override fun readText(path: String): String? = File(path).takeIf { it.exists() }?.readText()

    override fun writeText(path: String, text: String) {
        File(path).absoluteFile.parentFile?.mkdirs()
        File(path).writeText(text)
    }
}
