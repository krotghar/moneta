package app.moneytracker.feature.backup.model

import kotlin.time.Instant

data class BackupInfo(val createdAt: Instant, val schemaVersion: Long, val needsMigration: Boolean)

data class ExportResult(val fileName: String, val createdAt: Instant, val schemaVersion: Long)

@ConsistentCopyVisibility
data class PreparedRestore internal constructor(val info: BackupInfo, val stagingPath: String)

data class RestoreResult(val backupCreatedAt: Instant, val safetyCopyPath: String)
