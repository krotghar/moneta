package app.moneytracker.feature.backup.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.feature.backup.BackupOperations
import app.moneytracker.feature.backup.model.BackupException
import app.moneytracker.feature.backup.model.ExportTarget
import app.moneytracker.feature.backup.model.PreparedRestore
import app.moneytracker.feature.backup.model.RestoreSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Instant

class BackupViewModel(private val operations: BackupOperations) : ViewModel() {
    private val _state = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private val exportedAt = MutableStateFlow<Instant?>(null)

    /** Read from storage when the first subscriber appears, then follows the exports made here. */
    val lastExport: StateFlow<LastExport> = flow {
        val stored = operations.lastExportAt()
        emitAll(exportedAt.map { (it ?: stored)?.let(LastExport::At) ?: LastExport.Never })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LastExport.Loading)

    private var prepared: PreparedRestore? = null

    fun suggestedFileName(): String = operations.suggestedFileName()

    fun export(target: ExportTarget) {
        if (_state.value.isBusy) return
        _state.value = BackupUiState.Exporting
        viewModelScope.launch {
            _state.value = try {
                val result = operations.export(target)
                exportedAt.value = result.createdAt
                BackupUiState.Exported(result.fileName, result.createdAt)
            } catch (e: BackupException) {
                BackupUiState.Failed(e.error)
            }
        }
    }

    fun selectRestoreSource(source: RestoreSource) {
        if (_state.value.isBusy) return
        _state.value = BackupUiState.PreparingRestore
        viewModelScope.launch {
            _state.value = try {
                val result = operations.prepareRestore(source)
                prepared = result
                BackupUiState.ConfirmRestore(result.info)
            } catch (e: BackupException) {
                BackupUiState.Failed(e.error)
            }
        }
    }

    fun confirmRestore() {
        val current = prepared
        if (_state.value !is BackupUiState.ConfirmRestore || current == null) return
        _state.value = BackupUiState.Restoring
        prepared = null
        viewModelScope.launch {
            _state.value = try {
                val result = operations.restore(current)
                BackupUiState.Restored(result.backupCreatedAt)
            } catch (e: BackupException) {
                BackupUiState.Failed(e.error)
            }
        }
    }

    fun cancelRestore() {
        val current = prepared
        if (_state.value !is BackupUiState.ConfirmRestore || current == null) return
        prepared = null
        _state.value = BackupUiState.Idle
        operations.discard(current)
    }

    fun dismiss() {
        when (_state.value) {
            is BackupUiState.Exported, is BackupUiState.Restored, is BackupUiState.Failed ->
                _state.value = BackupUiState.Idle
            else -> Unit
        }
    }

    override fun onCleared() {
        prepared?.let { operations.discard(it) }
        prepared = null
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
