package app.moneytracker.feature.backup.internal

import app.cash.sqldelight.db.SqlDriver
import app.moneytracker.feature.backup.model.BackupFileFormat
import kotlin.time.Instant

internal data class BackupManifest(
    val format: String,
    val formatVersion: Long,
    val schemaVersion: Long,
    val createdAt: Instant,
)

private const val KEY_FORMAT = "format"
private const val KEY_FORMAT_VERSION = "format_version"
private const val KEY_SCHEMA_VERSION = "schema_version"
private const val KEY_CREATED_AT = "created_at"

internal fun BackupManifest.writeTo(driver: SqlDriver) {
    RawTransacter(driver).transaction {
        driver.execute(null, "CREATE TABLE backup_manifest (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)", 0)
        listOf(
            KEY_FORMAT to format,
            KEY_FORMAT_VERSION to formatVersion.toString(),
            KEY_SCHEMA_VERSION to schemaVersion.toString(),
            KEY_CREATED_AT to createdAt.toString(),
        ).forEach { (key, value) ->
            driver.execute(null, "INSERT INTO backup_manifest (key, value) VALUES (?, ?)", 2) {
                bindString(0, key)
                bindString(1, value)
            }
        }
    }
    driver.execute(null, "PRAGMA application_id = ${BackupFileFormat.APPLICATION_ID}", 0)
    checkpoint(driver)
}

internal fun readManifest(driver: SqlDriver): BackupManifest? {
    if (queryStrings(driver, "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'backup_manifest'").isEmpty()) {
        return null
    }
    val rows = queryStrings(driver, "SELECT key || char(10) || value FROM backup_manifest")
        .associate { it.substringBefore('\n') to it.substringAfter('\n') }
    return runCatching {
        BackupManifest(
            format = rows.getValue(KEY_FORMAT),
            formatVersion = rows.getValue(KEY_FORMAT_VERSION).toLong(),
            schemaVersion = rows.getValue(KEY_SCHEMA_VERSION).toLong(),
            createdAt = Instant.parse(rows.getValue(KEY_CREATED_AT)),
        )
    }.getOrNull()
}

internal fun integrityOk(driver: SqlDriver): Boolean =
    queryStrings(driver, "PRAGMA quick_check") == listOf("ok") &&
        queryStrings(driver, "PRAGMA foreign_key_check").isEmpty()

internal fun checkpoint(driver: SqlDriver) {
    queryStrings(driver, "PRAGMA wal_checkpoint(TRUNCATE)")
}
