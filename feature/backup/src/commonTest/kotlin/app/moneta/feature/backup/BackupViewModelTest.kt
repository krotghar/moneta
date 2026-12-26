package app.moneta.feature.backup

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.moneta.feature.backup.model.BackupError
import app.moneta.feature.backup.model.BackupException
import app.moneta.feature.backup.model.BackupInfo
import app.moneta.feature.backup.model.ExportResult
import app.moneta.feature.backup.model.ExportTarget
import app.moneta.feature.backup.model.PreparedRestore
import app.moneta.feature.backup.model.RestoreResult
import app.moneta.feature.backup.model.RestoreSource
import app.moneta.feature.backup.settings.BackupUiState
import app.moneta.feature.backup.settings.BackupViewModel
import app.moneta.feature.backup.settings.LastExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val T0 = Instant.fromEpochMilliseconds(1_600_000_000_000)
private val T1 = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val exportTarget = ExportTarget.Directory("out-dir")
private val restoreSource = RestoreSource("source-file")
private val backupInfo = BackupInfo(T1, schemaVersion = 1, needsMigration = false)
private val preparedBackup = PreparedRestore(backupInfo, stagingPath = "staging-x")
private val exportResult = ExportResult("backup-a.sqlite", T1, schemaVersion = 1)
private val restoreResult = RestoreResult(T1, safetyCopyPath = "safety-y")

@OptIn(ExperimentalCoroutinesApi::class)
class BackupViewModelTest {

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `WHEN export succeeds EXPECT exported state with file name and date`() = runTest {
        // Prepare
        val exported = mutableListOf<ExportTarget>()
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget): ExportResult {
                exported += target
                return exportResult
            }
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        val expected = BackupUiState.Exported("backup-a.sqlite", T1)

        // Do
        viewModel.export(exportTarget)
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
        assertEquals(listOf<ExportTarget>(exportTarget), exported)
    }

    @Test
    fun `WHEN export fails EXPECT failed state with io error`() = runTest {
        // Prepare
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget): ExportResult = throw BackupException(BackupError.Io)
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        val expected = BackupUiState.Failed(BackupError.Io)

        // Do
        viewModel.export(exportTarget)
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN export requested while exporting EXPECT single export call`() = runTest {
        // Prepare
        var exportCalls = 0
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget): ExportResult {
                exportCalls++
                return exportResult
            }
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        val expected = 1

        // Do
        viewModel.export(exportTarget)
        viewModel.export(exportTarget)
        advanceUntilIdle()
        val actual = exportCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restore source selected EXPECT confirm state with backup info`() = runTest {
        // Prepare
        val sources = mutableListOf<RestoreSource>()
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource): PreparedRestore {
                sources += source
                return preparedBackup
            }
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        val expected = BackupUiState.ConfirmRestore(backupInfo)

        // Do
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
        assertEquals(listOf(restoreSource), sources)
    }

    @Test
    fun `WHEN restore source is newer EXPECT failed state with newer version error`() = runTest {
        // Prepare
        val newer = BackupError.NewerVersion(backupVersion = 3, supportedVersion = 1)
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource): PreparedRestore = throw BackupException(newer)
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        val expected = BackupUiState.Failed(newer)

        // Do
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN restore confirmed EXPECT restored state and restore called with prepared backup`() = runTest {
        // Prepare
        val restored = mutableListOf<PreparedRestore>()
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = preparedBackup
            override suspend fun restore(prepared: PreparedRestore): RestoreResult {
                restored += prepared
                return restoreResult
            }
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        var forgotten = 0
        val viewModel = BackupViewModel(operations, onRestored = { forgotten++ })
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val expected = BackupUiState.Restored(T1)

        // Do
        viewModel.confirmRestore()
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
        assertEquals(listOf(preparedBackup), restored)
        assertEquals(1, forgotten)
    }

    @Test
    fun `WHEN restore cancelled EXPECT idle state and prepared backup discarded`() = runTest {
        // Prepare
        val discarded = mutableListOf<PreparedRestore>()
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = preparedBackup
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) {
                discarded += prepared
            }
        }
        val viewModel = BackupViewModel(operations)
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val expected = BackupUiState.Idle

        // Do
        viewModel.cancelRestore()
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
        assertEquals(listOf(preparedBackup), discarded)
    }

    @Test
    fun `WHEN restore rolled back EXPECT failed state with rolled back error`() = runTest {
        // Prepare
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = preparedBackup
            override suspend fun restore(prepared: PreparedRestore): RestoreResult =
                throw BackupException(BackupError.RolledBack)
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val expected = BackupUiState.Failed(BackupError.RolledBack)

        // Do
        viewModel.confirmRestore()
        advanceUntilIdle()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN confirm called without prepared backup EXPECT no restore call`() = runTest {
        // Prepare
        var restoreCalls = 0
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore): RestoreResult {
                restoreCalls++
                return restoreResult
            }
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        val expected = 0

        // Do
        viewModel.confirmRestore()
        advanceUntilIdle()
        val actual = restoreCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN result dismissed EXPECT idle state`() = runTest {
        // Prepare
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = exportResult
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        viewModel.export(exportTarget)
        advanceUntilIdle()
        val expected = BackupUiState.Idle

        // Do
        viewModel.dismiss()
        val actual = viewModel.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN export requested while restore awaits confirmation EXPECT no export call`() = runTest {
        // Prepare
        var exportCalls = 0
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget): ExportResult {
                exportCalls++
                return exportResult
            }
            override suspend fun prepareRestore(source: RestoreSource) = preparedBackup
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val expected = 0

        // Do
        viewModel.export(exportTarget)
        advanceUntilIdle()
        val actual = exportCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN second restore source selected while awaiting confirmation EXPECT single prepare call`() = runTest {
        // Prepare
        var prepareCalls = 0
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource): PreparedRestore {
                prepareCalls++
                return preparedBackup
            }
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val expected = 1

        // Do
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val actual = prepareCalls

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN view model cleared while awaiting confirmation EXPECT prepared backup discarded`() = runTest {
        // Prepare
        val discarded = mutableListOf<PreparedRestore>()
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = preparedBackup
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) {
                discarded += prepared
            }
        }
        val store = ViewModelStore()
        val viewModel = ViewModelProvider.create(
            store,
            viewModelFactory { initializer { BackupViewModel(operations) } },
        )[BackupViewModel::class]
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val expected = listOf(preparedBackup)

        // Do
        store.clear()
        val actual = discarded

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN view model created EXPECT last export time from operations`() = runTest {
        // Prepare
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = T0
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        backgroundScope.launch { viewModel.lastExport.collect {} }
        val expected: LastExport = LastExport.At(T0)

        // Do
        advanceUntilIdle()
        val actual = viewModel.lastExport.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN export succeeds EXPECT last export time is export date`() = runTest {
        // Prepare
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = T0
            override suspend fun export(target: ExportTarget) = exportResult
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        backgroundScope.launch { viewModel.lastExport.collect {} }
        advanceUntilIdle()
        val expected: LastExport = LastExport.At(T1)

        // Do
        viewModel.export(exportTarget)
        advanceUntilIdle()
        val actual = viewModel.lastExport.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN export fails EXPECT last export time unchanged`() = runTest {
        // Prepare
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = T0
            override suspend fun export(target: ExportTarget): ExportResult = throw BackupException(BackupError.Io)
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        backgroundScope.launch { viewModel.lastExport.collect {} }
        advanceUntilIdle()
        val expected: LastExport = LastExport.At(T0)

        // Do
        viewModel.export(exportTarget)
        advanceUntilIdle()
        val actual = viewModel.lastExport.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN view model created without subscribers EXPECT no last export read`() = runTest {
        // Prepare
        var reads = 0
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? {
                reads++
                return T0
            }
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val expected = 0

        // Do
        BackupViewModel(operations)
        advanceUntilIdle()
        val actual = reads

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN state is checked for every kind EXPECT only operations in progress or awaiting confirmation busy`() {
        // Prepare
        val expected = listOf(false, true, false, true, true, true, false, false)

        // Do
        val actual = listOf(
            BackupUiState.Idle,
            BackupUiState.Exporting,
            BackupUiState.Exported("a.sqlite", T1),
            BackupUiState.PreparingRestore,
            BackupUiState.ConfirmRestore(backupInfo),
            BackupUiState.Restoring,
            BackupUiState.Restored(T1),
            BackupUiState.Failed(BackupError.Io),
        ).map { it.isBusy }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing read yet EXPECT last export loading`() = runTest {
        // Prepare
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        val expected: LastExport = LastExport.Loading

        // Do
        val actual = viewModel.lastExport.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there was no export EXPECT last export never`() = runTest {
        // Prepare
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget) = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations)
        backgroundScope.launch { viewModel.lastExport.collect {} }
        val expected: LastExport = LastExport.Never

        // Do
        advanceUntilIdle()
        val actual = viewModel.lastExport.value

        // Check
        assertEquals(expected, actual)
    }
    @Test
    fun `WHEN device is in a family EXPECT restore source ignored and restore blocked`() = runTest {
        // Prepare
        val operations = object : BackupOperations {
            override fun suggestedFileName() = "unused"
            override suspend fun lastExportAt(): Instant? = null
            override suspend fun export(target: ExportTarget): ExportResult = error("unexpected")
            override suspend fun prepareRestore(source: RestoreSource) = error("unexpected")
            override suspend fun restore(prepared: PreparedRestore) = error("unexpected")
            override fun discard(prepared: PreparedRestore) = error("unexpected")
        }
        val viewModel = BackupViewModel(operations) { kotlinx.coroutines.flow.flowOf(true) }
        val expected = true to BackupUiState.Idle

        // Do
        advanceUntilIdle()
        viewModel.selectRestoreSource(restoreSource)
        advanceUntilIdle()
        val actual = viewModel.restoreBlocked.value to viewModel.state.value

        // Check
        assertEquals<Pair<Boolean, BackupUiState>>(expected, actual)
    }
}
