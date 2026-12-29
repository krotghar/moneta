package app.moneta.feature.backup.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.moneta.core.designsystem.ios.ActionRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.FormGroup
import app.moneta.core.designsystem.ios.GroupNote
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosPageQuestion
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.ValueRow
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.RestoreSource
import app.moneta.feature.backup.settings.BackupUiState
import app.moneta.feature.backup.settings.BackupViewModel
import app.moneta.feature.backup.settings.LastExport
import app.moneta.feature.backup.ui.BackupStatus
import app.moneta.feature.backup.ui.confirmation
import app.moneta.feature.backup.ui.format.formatBackupDate
import app.moneta.feature.backup.ui.message
import app.moneta.feature.backup.ui.toStatus
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.core.Koin
import platform.UIKit.UIViewController
import kotlin.time.Clock

/** What «Резервная копия» asks of the native shell. */
interface IosBackupNavigator {
    fun chooseFolder()

    fun chooseFile()

    fun ask(question: IosPageQuestion)

    fun showMessage(text: String)

    /** What the user has chosen is in use until `false`. */
    fun showBusy(busy: Boolean)
}

class IosBackupScreen(koin: Koin, private val navigator: IosBackupNavigator) : IosScreen() {
    private val model: BackupViewModel = keep("backup", koin.get())
    private val clock: Clock = koin.get()
    private val zone = TimeZone.currentSystemDefault()
    private val today get() = clock.now().toLocalDateTime(zone).date

    init {
        scope.launch { model.state.map { it.isBusy }.distinctUntilChanged().collect(navigator::showBusy) }
        scope.launch {
            model.state.collect { state ->
                when (state) {
                    is BackupUiState.ConfirmRestore -> {
                        val question = state.info.confirmation(zone, today)
                        navigator.ask(
                            IosPageQuestion(question.title, "Восстановить", destructive = true, text = question.text, cancel = model::cancelRestore, run = model::confirmRestore),
                        )
                    }
                    is BackupUiState.Exported, is BackupUiState.Restored -> Haptics.success()
                    is BackupUiState.Failed -> {
                        navigator.showMessage(state.error.message())
                        model.dismiss()
                    }
                    else -> Unit
                }
            }
        }
    }

    /** The place chosen by [IosBackupNavigator.chooseFolder]. */
    fun save(folder: String) = model.export(ExportTarget.Directory(folder))

    /** The file chosen by [IosBackupNavigator.chooseFile]. */
    fun restore(file: String) = model.selectRestoreSource(RestoreSource(file))

    override val controller: UIViewController = content {
        val state by model.state.collectAsState()
        val last by model.lastExport.collectAsState()
        val blocked by model.restoreBlocked.collectAsState()
        FormColumn(link) {
            FormGroup({
                when (val export = last) {
                    LastExport.Loading -> ValueRow("Последняя копия", "")
                    LastExport.Never -> ValueRow("Копий пока нет", "")
                    is LastExport.At -> ValueRow("Последняя копия", formatBackupDate(export.time, zone, today))
                }
            })
            if (!state.isBusy) {
                FormGroup(
                    { ActionRow("Сохранить копию", onClick = navigator::chooseFolder) },
                    if (blocked) null else ({ ActionRow("Восстановить из копии", onClick = navigator::chooseFile) }),
                )
                if (blocked) GroupNote("Чтобы восстановить данные из копии, сначала выйдите из семьи")
            }
            state.toStatus(zone, today)?.let { status -> if (status !is BackupStatus.Error) GroupNote(status.text) }
        }
    }
}
