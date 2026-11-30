package app.moneytracker.feature.backup.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneytracker.feature.backup.BackupOperations
import app.moneytracker.feature.backup.model.BackupException
import app.moneytracker.feature.backup.model.ExportTarget
import app.moneytracker.feature.backup.model.PreparedRestore
import app.moneytracker.feature.backup.model.RestoreSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class BackupViewModel(private val operations: BackupOperations) : ViewModel() {
    private val _state = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private var prepared: PreparedRestore? = null

    fun suggestedFileName(): String = operations.suggestedFileName()

    fun export(target: ExportTarget) {
        if (isBusy()) return
        _state.value = BackupUiState.Exporting
        viewModelScope.launch {
            _state.value = try {
                val result = operations.export(target)
                BackupUiState.Exported(result.fileName, result.createdAt)
            } catch (e: BackupException) {
                BackupUiState.Failed(e.error)
            }
        }
    }

    fun selectRestoreSource(source: RestoreSource) {
        if (isBusy()) return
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

    private fun isBusy(): Boolean = when (_state.value) {
        BackupUiState.Exporting, BackupUiState.PreparingRestore, BackupUiState.Restoring,
        is BackupUiState.ConfirmRestore -> true
        else -> false
    }
}
