package app.moneta.feature.backup

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlSchema
import app.moneta.feature.backup.internal.BackupManifest
import app.moneta.feature.backup.internal.DatabaseContentCopier
import app.moneta.feature.backup.internal.SqliteHeader
import app.moneta.feature.backup.internal.checkpoint
import app.moneta.feature.backup.internal.RawTransacter
import app.moneta.feature.backup.internal.integrityOk
import app.moneta.feature.backup.internal.readManifest
import app.moneta.feature.backup.internal.writeTo
import app.moneta.feature.backup.model.BackupError
import app.moneta.feature.backup.model.BackupException
import app.moneta.feature.backup.model.BackupFileFormat
import app.moneta.feature.backup.model.BackupInfo
import app.moneta.feature.backup.model.ExportResult
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.PreparedRestore
import app.moneta.feature.backup.model.RestoreResult
import app.moneta.feature.backup.model.RestoreSource
import app.moneta.feature.backup.platform.BackupPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface BackupOperations {
    fun suggestedFileName(): String
    suspend fun export(target: ExportTarget): ExportResult
    suspend fun prepareRestore(source: RestoreSource): PreparedRestore
    suspend fun restore(prepared: PreparedRestore): RestoreResult

    /** Time of the last successful export, kept outside the database; `null` if there was none. */
    suspend fun lastExportAt(): Instant?

    /** Removes the staging file; cheap and non-suspending so that it can run from `ViewModel.onCleared`. */
    fun discard(prepared: PreparedRestore)
}

class BackupService(
    private val liveDriver: SqlDriver,
    private val platform: BackupPlatform,
    private val schema: SqlSchema<QueryResult.Value<Unit>>,
    private val clock: Clock,
    private val timeZone: () -> TimeZone,
) : BackupOperations {

    private val exportStaging get() = "${platform.workDirectory}/export-staging.sqlite"
    private val preRestore get() = "${platform.workDirectory}/pre-restore.sqlite"
    private val lastExportFile get() = "${platform.workDirectoryPath}/last-export"

    override fun suggestedFileName(): String = BackupFileFormat.defaultFileName(clock.now(), timeZone())

    override suspend fun export(target: ExportTarget): ExportResult = withContext(platform.dispatcher) {
        val createdAt = clock.now()
        val staging = exportStaging
        try {
            guard(BackupError.Io) {
                writeSnapshot(staging, createdAt)
                val name = platform.writeDocument(target, BackupFileFormat.defaultFileName(createdAt, timeZone()), staging)
                ExportResult(name, createdAt, schema.version)
            }.also { rememberExport(createdAt) }
        } finally {
            platform.deleteDatabaseFile(staging)
        }
    }

    override suspend fun lastExportAt(): Instant? = withContext(platform.dispatcher) {
        try {
            platform.readText(lastExportFile)?.trim()?.toLongOrNull()?.let(Instant::fromEpochMilliseconds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
    }

    private fun rememberExport(createdAt: Instant) {
        try {
            platform.writeText(lastExportFile, createdAt.toEpochMilliseconds().toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // The export itself succeeded; losing the "last copy" mark must not turn it into an error.
        }
    }

    override suspend fun prepareRestore(source: RestoreSource): PreparedRestore = withContext(platform.dispatcher) {
        val workDirectory = platform.workDirectory
        guard(BackupError.Io) {
            platform.listFileNames(workDirectory)
                .filter { it.startsWith(STAGING_PREFIX) }
                .forEach { platform.deleteDatabaseFile("$workDirectory/$it") }
        }
        guard(BackupError.Io) { checkHeader(platform.readDocumentPrefix(source, SqliteHeader.SIZE)) }
        val staging = "$workDirectory/$STAGING_PREFIX${Uuid.random()}.sqlite"
        try {
            guard(BackupError.Io) { platform.readDocument(source, staging) }
            val header = guard(BackupError.Io) { checkHeader(platform.readPrefix(staging, SqliteHeader.SIZE)) }
            val manifest = guard(BackupError.Corrupted) {
                platform.openDatabase(staging).use { d ->
                    val manifest = readManifest(d)
                    if (manifest == null || manifest.format != BackupFileFormat.FORMAT) {
                        throw BackupException(BackupError.NotABackup)
                    }
                    if (manifest.formatVersion > BackupFileFormat.FORMAT_VERSION) {
                        throw BackupException(
                            BackupError.UnsupportedFormat(manifest.formatVersion, BackupFileFormat.FORMAT_VERSION),
                        )
                    }
                    if (manifest.schemaVersion != header.userVersion) throw BackupException(BackupError.Corrupted)
                    if (!integrityOk(d)) throw BackupException(BackupError.Corrupted)
                    d.execute(null, "DROP TABLE backup_manifest", 0)
                    d.execute(null, "PRAGMA application_id = 0", 0)
                    if (header.userVersion < schema.version) {
                        try {
                            RawTransacter(d).transaction {
                                schema.migrate(d, header.userVersion, schema.version)
                                d.execute(null, "PRAGMA user_version = ${schema.version}", 0)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            throw BackupException(BackupError.MigrationFailed, e)
                        }
                    }
                    if (DatabaseContentCopier.columnLayout(d) != DatabaseContentCopier.columnLayout(liveDriver)) {
                        throw BackupException(BackupError.Corrupted)
                    }
                    checkpoint(d)
                    manifest
                }
            }
            PreparedRestore(
                BackupInfo(manifest.createdAt, header.userVersion, header.userVersion < schema.version),
                staging,
            )
        } catch (e: Throwable) {
            platform.deleteDatabaseFile(staging)
            throw e
        }
    }

    override suspend fun restore(prepared: PreparedRestore): RestoreResult = withContext(platform.dispatcher) {
        val staging = prepared.stagingPath
        if (!staging.startsWith("${platform.workDirectory}/") || ".." in staging) throw BackupException(BackupError.Io)
        try {
            if (!platform.exists(staging)) throw BackupException(BackupError.Io)
            val safetyCopy = preRestore
            guard(BackupError.Io) { writeSnapshot(safetyCopy, clock.now()) }
            val stagingDriver = guard(BackupError.RolledBack) { platform.openDatabase(staging) }
            val tables = try {
                guard(BackupError.RolledBack) { DatabaseContentCopier.replaceContents(stagingDriver, liveDriver) }
            } finally {
                runCatching { stagingDriver.close() }
            }
            liveDriver.notifyListeners(*tables.toTypedArray())
            RestoreResult(prepared.info.createdAt, safetyCopy)
        } finally {
            platform.deleteDatabaseFile(staging)
        }
    }

    override fun discard(prepared: PreparedRestore) {
        platform.deleteDatabaseFile(prepared.stagingPath)
    }

    private fun checkHeader(bytes: ByteArray): SqliteHeader {
        val header = SqliteHeader.parse(bytes)
        if (header == null || header.applicationId != BackupFileFormat.APPLICATION_ID || header.userVersion < 1) {
            throw BackupException(BackupError.NotABackup)
        }
        if (header.userVersion > schema.version) {
            throw BackupException(BackupError.NewerVersion(header.userVersion, schema.version))
        }
        return header
    }

    private fun writeSnapshot(path: String, createdAt: Instant) {
        platform.createDatabase(path, schema).use { snapshot ->
            DatabaseContentCopier.replaceContents(liveDriver, snapshot)
            BackupManifest(BackupFileFormat.FORMAT, BackupFileFormat.FORMAT_VERSION, schema.version, createdAt)
                .writeTo(snapshot)
        }
    }

    private inline fun <T> guard(error: BackupError, block: () -> T): T = try {
        block()
    } catch (e: BackupException) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw BackupException(error, e)
    }

    private companion object {
        const val STAGING_PREFIX = "restore-staging-"
    }
}

/** `SqlDriver` is `AutoCloseable` only on the JVM, so `use` from the stdlib does not reach it in the browser. */
private inline fun <R> SqlDriver.use(block: (SqlDriver) -> R): R =
    try {
        block(this)
    } finally {
        close()
    }
