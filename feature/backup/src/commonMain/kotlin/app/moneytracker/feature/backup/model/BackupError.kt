package app.moneytracker.feature.backup.model

sealed interface BackupError {
    /** Not SQLite, foreign application id, or missing/broken backup manifest. */
    data object NotABackup : BackupError

    data class NewerVersion(val backupVersion: Long, val supportedVersion: Long) : BackupError

    /** The file has a newer backup container format than this app understands. */
    data class UnsupportedFormat(val formatVersion: Long, val supportedFormatVersion: Long) : BackupError

    /** Integrity check failed, manifest differs from the header, or the table set is wrong. */
    data object Corrupted : BackupError

    data object MigrationFailed : BackupError

    /** Replacement failed, the transaction was rolled back, data is unchanged. */
    data object RolledBack : BackupError

    /** File read/write failure, no space, revoked access. */
    data object Io : BackupError
}

class BackupException(val error: BackupError, cause: Throwable? = null) : Exception(error.toString(), cause)
