package app.moneytracker.feature.backup.ui

import app.moneytracker.feature.backup.model.BackupError
import app.moneytracker.feature.backup.model.BackupInfo
import app.moneytracker.feature.backup.settings.BackupUiState
import app.moneytracker.feature.backup.ui.format.formatBackupDate
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

internal sealed interface BackupStatus {
    val text: String

    data class Progress(override val text: String) : BackupStatus
    data class Success(override val text: String) : BackupStatus
    data class Error(override val text: String) : BackupStatus
}

internal fun BackupUiState.toStatus(timeZone: TimeZone, today: LocalDate): BackupStatus? = when (this) {
    BackupUiState.Idle, is BackupUiState.ConfirmRestore -> null
    BackupUiState.Exporting -> BackupStatus.Progress("Сохраняем копию…")
    BackupUiState.PreparingRestore -> BackupStatus.Progress("Проверяем файл…")
    BackupUiState.Restoring -> BackupStatus.Progress("Восстанавливаем данные…")
    is BackupUiState.Exported -> BackupStatus.Success("Копия сохранена: $fileName")
    is BackupUiState.Restored ->
        BackupStatus.Success("Данные восстановлены из копии от ${formatBackupDate(backupCreatedAt, timeZone, today)}")
    is BackupUiState.Failed -> BackupStatus.Error(error.message())
}

internal fun BackupError.message(): String = when (this) {
    BackupError.NotABackup -> "Это не резервная копия Money Tracker. Данные не изменены."
    is BackupError.NewerVersion, is BackupError.UnsupportedFormat ->
        "Копия сделана в более новой версии приложения. Обновите приложение и повторите."
    BackupError.Corrupted -> "Файл копии повреждён. Данные не изменены."
    BackupError.MigrationFailed -> "Не удалось обновить копию до текущей версии. Данные не изменены."
    BackupError.RolledBack -> "Восстановление не удалось, данные остались прежними."
    BackupError.Io -> "Не удалось прочитать или записать файл. Проверьте доступ к нему и свободное место."
}

internal data class RestoreConfirmation(val title: String, val text: String)

internal fun BackupInfo.confirmation(timeZone: TimeZone, today: LocalDate): RestoreConfirmation {
    val date = formatBackupDate(createdAt, timeZone, today)
    val base = "Копия от $date. Все данные на устройстве будут заменены данными из этой копии."
    val text = if (needsMigration) {
        "$base\n\nКопия сделана в предыдущей версии приложения, данные будут обновлены."
    } else {
        base
    }
    return RestoreConfirmation("Восстановить копию?", text)
}
