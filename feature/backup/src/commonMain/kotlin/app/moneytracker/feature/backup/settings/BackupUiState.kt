package app.moneytracker.feature.backup.settings

import app.moneytracker.feature.backup.model.BackupError
import app.moneytracker.feature.backup.model.BackupInfo
import kotlin.time.Instant

sealed interface BackupUiState {
    data object Idle : BackupUiState
    data object Exporting : BackupUiState
    data class Exported(val fileName: String, val createdAt: Instant) : BackupUiState
    data object PreparingRestore : BackupUiState
    data class ConfirmRestore(val info: BackupInfo) : BackupUiState
    data object Restoring : BackupUiState
    data class Restored(val backupCreatedAt: Instant) : BackupUiState
    data class Failed(val error: BackupError) : BackupUiState

    /** A backup operation runs or awaits confirmation: new actions are not accepted. */
    val isBusy: Boolean
        get() = when (this) {
            Exporting, PreparingRestore, Restoring, is ConfirmRestore -> true
            Idle, is Exported, is Restored, is Failed -> false
        }
}
