package app.moneytracker.feature.backup.ui

import app.moneytracker.feature.backup.model.BackupError
import app.moneytracker.feature.backup.model.BackupInfo
import app.moneytracker.feature.backup.settings.BackupUiState
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val yerevan = TimeZone.of("Asia/Yerevan")
private val today = LocalDate(2026, 11, 30)
private val backupCreatedAt = Instant.parse("2026-11-28T17:40:00Z")
private const val NEWER_APP_TEXT = "Копия сделана в более новой версии приложения. Обновите приложение и повторите."

class BackupTextsTest {

    @Test
    fun `WHEN error is not a backup EXPECT file is not a backup text`() {
        // Prepare
        val expected = "Это не резервная копия Money Tracker. Данные не изменены."

        // Do
        val actual = BackupError.NotABackup.message()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN error is newer version EXPECT update the app text`() {
        // Prepare
        val expected = NEWER_APP_TEXT

        // Do
        val actual = BackupError.NewerVersion(backupVersion = 3, supportedVersion = 1).message()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN error is unsupported format EXPECT update the app text`() {
        // Prepare
        val expected = NEWER_APP_TEXT

        // Do
        val actual = BackupError.UnsupportedFormat(formatVersion = 2, supportedFormatVersion = 1).message()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN error is corrupted EXPECT damaged file text`() {
        // Prepare
        val expected = "Файл копии повреждён. Данные не изменены."

        // Do
        val actual = BackupError.Corrupted.message()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN error is migration failed EXPECT cannot update backup text`() {
        // Prepare
        val expected = "Не удалось обновить копию до текущей версии. Данные не изменены."

        // Do
        val actual = BackupError.MigrationFailed.message()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN error is rolled back EXPECT data stayed text`() {
        // Prepare
        val expected = "Восстановление не удалось, данные остались прежними."

        // Do
        val actual = BackupError.RolledBack.message()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN error is io EXPECT file access text`() {
        // Prepare
        val expected = "Не удалось прочитать или записать файл. Проверьте доступ к нему и свободное место."

        // Do
        val actual = BackupError.Io.message()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN state is exported EXPECT success status with file name`() {
        // Prepare
        val expected: BackupStatus? = BackupStatus.Success("Копия сохранена: backup-a.sqlite")

        // Do
        val actual = BackupUiState.Exported("backup-a.sqlite", backupCreatedAt).toStatus(yerevan, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN state is restored EXPECT success status with backup date`() {
        // Prepare
        val expected: BackupStatus? = BackupStatus.Success("Данные восстановлены из копии от 28 ноября, 21:40")

        // Do
        val actual = BackupUiState.Restored(backupCreatedAt).toStatus(yerevan, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN state is failed EXPECT error status with error text`() {
        // Prepare
        val expected: BackupStatus? = BackupStatus.Error("Файл копии повреждён. Данные не изменены.")

        // Do
        val actual = BackupUiState.Failed(BackupError.Corrupted).toStatus(yerevan, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN state is idle or awaiting confirmation EXPECT no status`() {
        // Prepare
        val confirm = BackupUiState.ConfirmRestore(BackupInfo(backupCreatedAt, 1, needsMigration = false))
        val expected = listOf<BackupStatus?>(null, null)

        // Do
        val actual = listOf(BackupUiState.Idle, confirm).map { it.toStatus(yerevan, today) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN state is busy EXPECT progress statuses`() {
        // Prepare
        val expected = listOf<BackupStatus?>(
            BackupStatus.Progress("Сохраняем копию…"),
            BackupStatus.Progress("Проверяем файл…"),
            BackupStatus.Progress("Восстанавливаем данные…"),
        )

        // Do
        val actual = listOf(BackupUiState.Exporting, BackupUiState.PreparingRestore, BackupUiState.Restoring)
            .map { it.toStatus(yerevan, today) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup needs no migration EXPECT confirmation with date only`() {
        // Prepare
        val info = BackupInfo(backupCreatedAt, schemaVersion = 1, needsMigration = false)
        val expected = RestoreConfirmation(
            "Восстановить копию?",
            "Копия от 28 ноября, 21:40. Все данные на устройстве будут заменены данными из этой копии.",
        )

        // Do
        val actual = info.confirmation(yerevan, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup needs migration EXPECT confirmation with update note`() {
        // Prepare
        val info = BackupInfo(backupCreatedAt, schemaVersion = 1, needsMigration = true)
        val expected = RestoreConfirmation(
            "Восстановить копию?",
            "Копия от 28 ноября, 21:40. Все данные на устройстве будут заменены данными из этой копии." +
                "\n\nКопия сделана в предыдущей версии приложения, данные будут обновлены.",
        )

        // Do
        val actual = info.confirmation(yerevan, today)

        // Check
        assertEquals(expected, actual)
    }
}
