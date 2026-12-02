package app.moneta.feature.backup.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.moneta.feature.backup.settings.BackupUiState
import app.moneta.feature.backup.settings.BackupViewModel
import app.moneta.feature.backup.settings.LastExport
import app.moneta.feature.backup.ui.picker.rememberBackupFilePicker
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/** The backup card with its restore confirmation, wired to [backup] and the system file chooser. */
@Composable
internal fun BackupSection(backup: BackupViewModel, modifier: Modifier = Modifier) {
    val state by backup.state.collectAsState()
    val lastExport by backup.lastExport.collectAsState()
    val restoreBlocked by backup.restoreBlocked.collectAsState()
    val picker = rememberBackupFilePicker(
        onExportTarget = backup::export,
        onRestoreSource = backup::selectRestoreSource,
    )
    val timeZone = remember { TimeZone.currentSystemDefault() }
    val today = remember { Clock.System.now().toLocalDateTime(timeZone).date }
    BackupSectionContent(
        state = state,
        lastExport = lastExport,
        timeZone = timeZone,
        today = today,
        onExport = { picker.pickExportTarget(backup.suggestedFileName()) },
        onRestore = picker::pickRestoreSource,
        onDismissStatus = backup::dismiss,
        onConfirmRestore = backup::confirmRestore,
        onCancelRestore = backup::cancelRestore,
        modifier = modifier,
        restoreBlocked = restoreBlocked,
    )
}

@Composable
internal fun BackupSectionContent(
    state: BackupUiState,
    lastExport: LastExport,
    timeZone: TimeZone,
    today: LocalDate,
    onExport: () -> Unit,
    onRestore: () -> Unit,
    onDismissStatus: () -> Unit,
    onConfirmRestore: () -> Unit,
    onCancelRestore: () -> Unit,
    modifier: Modifier = Modifier,
    restoreBlocked: Boolean = false,
) {
    BackupCard(
        lastExport = lastExport,
        state = state,
        timeZone = timeZone,
        today = today,
        onExport = onExport,
        onRestore = onRestore,
        onDismissStatus = onDismissStatus,
        modifier = modifier,
        restoreBlocked = restoreBlocked,
    )
    if (state is BackupUiState.ConfirmRestore) {
        RestoreConfirmDialog(
            confirmation = state.info.confirmation(timeZone, today),
            onConfirm = onConfirmRestore,
            onCancel = onCancelRestore,
        )
    }
}
