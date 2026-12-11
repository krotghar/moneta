package app.moneta.feature.update

import app.moneta.core.model.common.SyncServerAddress
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.Volatile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock

enum class UpdateFailure { NoServer, Network, BadManifest, HashMismatch, Storage }

sealed interface UpdateState {
    data object Idle : UpdateState

    data object Checking : UpdateState

    data object UpToDate : UpdateState

    data class CheckFailed(val reason: UpdateFailure) : UpdateState

    data class Available(val info: UpdateInfo, val auto: Boolean) : UpdateState

    data class Downloading(val info: UpdateInfo, val receivedBytes: Long, val totalBytes: Long?) : UpdateState

    data class DownloadFailed(val info: UpdateInfo, val reason: UpdateFailure) : UpdateState

    data class ReadyToInstall(val info: UpdateInfo, val path: String, val needsPermission: Boolean) : UpdateState
}

private fun UpdateState.hasUpdate(): Boolean =
    this is UpdateState.Available || this is UpdateState.Downloading || this is UpdateState.DownloadFailed || this is UpdateState.ReadyToInstall

/**
 * Checks for a new app version, downloads it and hands the file to the system installer. Long work (the download)
 * runs in [scope], so a closed sheet or a left screen does not interrupt it.
 */
class UpdateController(
    private val client: HttpClient,
    private val serverAddress: SyncServerAddress,
    private val store: UpdateStore,
    private val platform: UpdatePlatform,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()

    private val mutableLastCheckAt = MutableStateFlow<Long?>(null)
    val lastCheckAt: StateFlow<Long?> = mutableLastCheckAt.asStateFlow()

    private val mutableSheetVisible = MutableStateFlow(false)
    val sheetVisible: StateFlow<Boolean> = mutableSheetVisible.asStateFlow()

    private val mutableNudge = MutableStateFlow<UpdateInfo?>(null)

    /** A version the reminder snackbar should announce now. */
    val nudge: StateFlow<UpdateInfo?> = mutableNudge.asStateFlow()

    private val mutableHasUpdate = MutableStateFlow(false)

    /** A new version is found and not installed yet: the dot on the «Ещё» tab and on the row. */
    val hasUpdate: StateFlow<Boolean> = mutableHasUpdate.asStateFlow()

    private val mutableRequired = MutableStateFlow(if (platform.supported) null else false)

    /**
     * The server requires a newer version than the installed one: the app is blocked until it is updated.
     * `null` until the start check has read the stored answer.
     */
    val required: StateFlow<Boolean?> = mutableRequired.asStateFlow()

    private val checkRunning = MutableStateFlow(false)

    @Volatile
    private var downloadJob: Job? = null

    @Volatile
    private var downloadId = 0

    @Volatile
    private var downloadPath: String? = null

    // The verified file was handed to the installer while the app could not show it (in the background).
    @Volatile
    private var installerPending = false

    // Failed checks count too: the server is not asked on every switch back to the app while it does not answer.
    @Volatile
    private var lastAttemptAt: Long? = null

    // Until the start check is over, a return to the app does not check: the start check does.
    @Volatile
    private var started = false

    // The sync server refused this version before the start check: that check goes to the network in any case.
    @Volatile
    private var outdatedPending = false

    private sealed interface Fetched {
        data class Found(val info: UpdateInfo) : Fetched

        data object NoManifest : Fetched

        data class Error(val reason: UpdateFailure) : Fetched
    }

    /** Automatic check at app start: the cached found version, then the network when due; silent on errors. */
    suspend fun checkOnStart() {
        if (!platform.supported) return
        val current = platform.currentVersionCode()
        if (current == null) {
            mutableRequired.value = false
            return
        }
        try {
            mutableLastCheckAt.value = store.lastCheckAt()
            // After the restore: a blocking screen without the restored state would show the wrong page first.
            restoreFromCache(current)
            mutableRequired.value = UpdatePolicy.isRequired(store.available(), current)
            val server = serverAddress.current()
            if (server != null && (outdatedPending || isCheckDue())) {
                outdatedPending = false
                runCheck(server, current, auto = true)
            }
            offerNudge()
        } finally {
            if (mutableRequired.value == null) mutableRequired.value = false
            started = true
            // A refusal that came after the network decision above is not lost.
            if (outdatedPending) {
                outdatedPending = false
                scope.launch { checkOutdated() }
            }
        }
    }

    /** Whether sync must stay off: read from the stored answer, so it works in a process without the UI. */
    suspend fun blocksSync(): Boolean {
        if (!platform.supported) return false
        val current = platform.currentVersionCode() ?: return false
        return UpdatePolicy.isRequired(store.available(), current)
    }

    /** The sync server refused this version (426): the manifest is asked now, without the 10-minute limit. */
    fun onServerOutdated() {
        if (!platform.supported) return
        if (!started) {
            outdatedPending = true
            return
        }
        scope.launch { checkOutdated() }
    }

    private suspend fun checkOutdated() {
        val current = platform.currentVersionCode() ?: return
        val server = serverAddress.current() ?: return
        runCheck(server, current, auto = true)
    }

    /** Manual check: ignores the 10-minute limit and shows errors. */
    suspend fun checkNow() {
        if (!platform.supported) return
        val current = platform.currentVersionCode() ?: return
        if (!canStartCheck(state.value)) return
        val server = serverAddress.current()
        if (server == null) {
            transition(UpdateState.CheckFailed(UpdateFailure.NoServer), ::canStartCheck)
            return
        }
        runCheck(server, current, auto = false)
    }

    /** A tap on the settings row: check, or open the sheet when there is something to show. */
    fun onRowClick() {
        when (state.value) {
            UpdateState.Idle, UpdateState.UpToDate, is UpdateState.CheckFailed -> scope.launch { checkNow() }
            UpdateState.Checking -> Unit
            else -> openSheet()
        }
    }

    fun openSheet() {
        mutableSheetVisible.value = true
    }

    /** Closes the sheet; leaving the permission page also forgets that the user went to the settings. */
    fun hideSheet() {
        mutableSheetVisible.value = false
        if ((state.value as? UpdateState.ReadyToInstall)?.needsPermission == true) {
            scope.launch { store.setAwaitingPermission(null) }
        }
    }

    /** «Позже»: the reminder waits a day, the version and the dot stay. */
    fun later() {
        val info = infoOf(state.value)
        mutableSheetVisible.value = false
        mutableNudge.value = null
        scope.launch {
            if (info != null) store.setNudge(UpdateNudge(info.versionCode, nowMillis()))
            store.setAwaitingPermission(null)
        }
    }

    /** The snackbar was shown: the next one for this version waits a day. */
    fun onNudgeShown(info: UpdateInfo) {
        mutableNudge.value = null
        scope.launch { store.setNudge(UpdateNudge(info.versionCode, nowMillis())) }
    }

    /** «Обновить», «Скачать заново», «Повторить»: the install step for a downloaded file, otherwise a download. */
    fun update() {
        when (val current = state.value) {
            is UpdateState.ReadyToInstall -> scope.launch { proceedInstall(current) }
            is UpdateState.Available -> startDownload(current.info)
            is UpdateState.DownloadFailed -> startDownload(current.info)
            else -> Unit
        }
    }

    fun cancelDownload() {
        val current = state.value as? UpdateState.Downloading ?: return
        downloadId++
        if (!transition(UpdateState.Available(current.info, auto = false)) { it is UpdateState.Downloading }) return
        downloadJob?.cancel()
        downloadPath?.let { runCatching { platform.delete(it) } }
    }

    /** «Закрыть» on an error page. */
    fun closeFailure() {
        val current = state.value as? UpdateState.DownloadFailed ?: return
        commit(UpdateState.Available(current.info, auto = false))
        mutableSheetVisible.value = false
    }

    /** The user goes to the Android settings: if the process dies there, the next start continues the install. */
    fun openPermissionSettings() {
        val current = state.value as? UpdateState.ReadyToInstall
        if (current != null) scope.launch { store.setAwaitingPermission(current.info.versionCode) }
        platform.openInstallPermissionSettings()
    }

    /** Called on every return to the app: an automatic check when due; a granted permission continues the install. */
    fun onResumed() {
        if (started) scope.launch { checkOnReturn() }
        val current = state.value as? UpdateState.ReadyToInstall ?: return
        if (current.needsPermission) {
            if ((mutableSheetVisible.value || mutableRequired.value == true) && platform.canInstall()) scope.launch { proceedInstall(current) }
        } else if (installerPending) {
            // The file was ready while the app was in the background: the system did not let the installer open.
            installerPending = false
            scope.launch { platform.install(current.path) }
        }
    }

    /** Called when the app leaves the foreground: an installer that was started has been shown by now. */
    fun onPaused() {
        installerPending = false
    }

    private fun nowMillis(): Long = clock.now().toEpochMilliseconds()

    // While blocked, every start and return asks the server: a lifted minimum unblocks the app at once.
    private fun isCheckDue(): Boolean =
        mutableRequired.value == true || UpdatePolicy.isCheckDue(nowMillis(), lastAttemptAt ?: mutableLastCheckAt.value)

    private suspend fun checkOnReturn() {
        val current = platform.currentVersionCode() ?: return
        val server = serverAddress.current() ?: return
        if (!isCheckDue()) return
        runCheck(server, current, auto = true)
        offerNudge()
    }

    private fun commit(next: UpdateState) {
        mutableState.value = next
        mutableHasUpdate.value = next.hasUpdate()
    }

    private fun canStartCheck(state: UpdateState): Boolean =
        state == UpdateState.Idle || state == UpdateState.UpToDate || state is UpdateState.CheckFailed

    private fun canStartDownload(state: UpdateState): Boolean = state is UpdateState.Available || state is UpdateState.DownloadFailed

    /** Atomically moves to [next] when the current state satisfies [allowed]: the guard against parallel work. */
    private fun transition(next: UpdateState, allowed: (UpdateState) -> Boolean): Boolean {
        while (true) {
            val current = mutableState.value
            if (!allowed(current)) return false
            if (mutableState.compareAndSet(current, next)) {
                mutableHasUpdate.value = next.hasUpdate()
                return true
            }
        }
    }

    private fun infoOf(state: UpdateState): UpdateInfo? = when (state) {
        is UpdateState.Available -> state.info
        is UpdateState.Downloading -> state.info
        is UpdateState.DownloadFailed -> state.info
        is UpdateState.ReadyToInstall -> state.info
        else -> null
    }

    private suspend fun restoreFromCache(current: Int) {
        val cached = store.available() ?: return
        if (!UpdatePolicy.isNewer(cached, current)) {
            // Installed already: the cache and the downloaded file are no longer needed.
            store.setAvailable(null)
            store.setAwaitingPermission(null)
            platform.downloadedApk(cached.versionCode)?.let { runCatching { platform.delete(it) } }
            return
        }
        if (state.value != UpdateState.Idle) return
        // The file is checked before the state changes: a download started meanwhile would clear its folder.
        val path = platform.downloadedApk(cached.versionCode)
        val verified = path != null && fileMatches(path, cached.sha256)
        if (path != null && !verified) runCatching { platform.delete(path) }
        val canInstall = platform.canInstall()
        val next = if (verified && path != null) {
            UpdateState.ReadyToInstall(cached, path, needsPermission = !canInstall)
        } else {
            UpdateState.Available(cached, auto = true)
        }
        if (!transition(next) { it == UpdateState.Idle }) return
        if (!verified || path == null || store.awaitingPermission() != cached.versionCode) return
        if (canInstall) {
            store.setAwaitingPermission(null)
            platform.install(path)
        } else {
            openSheet()
        }
    }

    private suspend fun fileMatches(path: String, expected: String): Boolean = withContext(Dispatchers.Default) {
        try {
            val hasher = Sha256Hasher()
            val source = platform.openSource(path)
            try {
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    hasher.update(buffer, 0, read)
                }
            } finally {
                source.close()
            }
            hashMatches(expected, hasher.digestHex())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun offerNudge() {
        if (mutableRequired.value == true) return
        val available = state.value as? UpdateState.Available ?: return
        if (UpdatePolicy.isNudgeDue(nowMillis(), available.info.versionCode, store.nudge())) mutableNudge.value = available.info
    }

    private suspend fun runCheck(server: String, current: Int, auto: Boolean) {
        if (!checkRunning.compareAndSet(false, true)) return
        try {
            // Over a version found earlier the state does not blink to «Проверяем…».
            val showChecking = canStartCheck(state.value)
            if (showChecking && !transition(UpdateState.Checking, ::canStartCheck)) return
            val previousAttemptAt = lastAttemptAt
            lastAttemptAt = nowMillis()
            val fetched = try {
                fetch(server)
            } catch (e: CancellationException) {
                // A check cancelled with the screen (a rotation at start) did not reach the server: the next one is due.
                lastAttemptAt = previousAttemptAt
                if (showChecking) transition(UpdateState.Idle) { it == UpdateState.Checking }
                throw e
            }
            when (fetched) {
                is Fetched.Found -> {
                    saveCheckTime()
                    if (UpdatePolicy.isNewer(fetched.info, current)) {
                        store.setAvailable(fetched.info)
                        val required = UpdatePolicy.isRequired(fetched.info, current)
                        if (required) dropBelowMinimum(fetched.info)
                        mutableRequired.value = required
                        applyAvailable(fetched.info, auto)
                    } else {
                        store.setAvailable(null)
                        mutableRequired.value = false
                        applyUpToDate(auto)
                    }
                }
                Fetched.NoManifest -> {
                    saveCheckTime()
                    store.setAvailable(null)
                    mutableRequired.value = false
                    applyUpToDate(auto)
                }
                is Fetched.Error -> transition(if (auto) UpdateState.Idle else UpdateState.CheckFailed(fetched.reason)) { it == UpdateState.Checking }
            }
        } finally {
            checkRunning.value = false
        }
    }

    private suspend fun saveCheckTime() {
        val now = nowMillis()
        store.setLastCheckAt(now)
        mutableLastCheckAt.value = now
    }

    /** A version below the new minimum that is being downloaded or waits to be installed gives way to [info]. */
    private suspend fun dropBelowMinimum(info: UpdateInfo) {
        val min = info.minVersionCode ?: return
        val current = state.value
        val stale = infoOf(current) ?: return
        if (stale.versionCode >= min) return
        val path = (current as? UpdateState.ReadyToInstall)?.path ?: (current as? UpdateState.Downloading)?.let { downloadPath }
        // Download progress replaces the state object: the version is compared, not the object.
        if (!transition(UpdateState.Available(info, auto = true)) { it !is UpdateState.Available && infoOf(it)?.versionCode == stale.versionCode }) return
        downloadId++
        if (current is UpdateState.Downloading) downloadJob?.cancel()
        path?.let { runCatching { platform.delete(it) } }
        store.setAwaitingPermission(null)
    }

    private fun applyAvailable(info: UpdateInfo, auto: Boolean) {
        transition(UpdateState.Available(info, auto)) {
            it == UpdateState.Checking || it is UpdateState.Available || it == UpdateState.Idle
        }
    }

    private fun applyUpToDate(auto: Boolean) {
        transition(if (auto) UpdateState.Idle else UpdateState.UpToDate) { it == UpdateState.Checking || it is UpdateState.Available }
    }

    private suspend fun fetch(server: String): Fetched {
        val url = updateManifestUrl(server)
        return try {
            val response = client.get(url)
            when {
                response.status == HttpStatusCode.NotFound -> Fetched.NoManifest
                !response.status.isSuccess() -> Fetched.Error(UpdateFailure.Network)
                else -> try {
                    Fetched.Found(UpdateManifest.parse(response.bodyAsText(), url))
                } catch (e: UpdateManifestException) {
                    Fetched.Error(UpdateFailure.BadManifest)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Fetched.Error(UpdateFailure.Network)
        }
    }

    private fun startDownload(info: UpdateInfo) {
        if (!transition(UpdateState.Downloading(info, 0, info.sizeBytes), ::canStartDownload)) return
        val id = ++downloadId
        downloadJob = scope.launch { runDownload(info, id) }
    }

    private suspend fun proceedInstall(ready: UpdateState.ReadyToInstall) {
        if (platform.canInstall()) {
            store.setAwaitingPermission(null)
            commit(ready.copy(needsPermission = false))
            installerPending = true
            platform.install(ready.path)
        } else {
            commit(ready.copy(needsPermission = true))
        }
    }

    private fun isDownloading(state: UpdateState, info: UpdateInfo, id: Int): Boolean =
        state is UpdateState.Downloading && state.info.versionCode == info.versionCode && downloadId == id

    private suspend fun runDownload(info: UpdateInfo, id: Int) {
        val path = try {
            platform.apkFile(info.versionCode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            transition(UpdateState.DownloadFailed(info, UpdateFailure.Storage)) { isDownloading(it, info, id) }
            return
        }
        downloadPath = path
        val failure = try {
            downloadTo(info, path, id)
        } catch (e: CancellationException) {
            // Cancelled by the user: `cancelDownload` has done the clean-up. Cancelled with the scope: undo here.
            if (transition(UpdateState.Available(info, auto = false)) { isDownloading(it, info, id) }) {
                runCatching { platform.delete(path) }
            }
            throw e
        }
        if (failure != null) {
            transition(UpdateState.DownloadFailed(info, failure)) { isDownloading(it, info, id) }
            return
        }
        val canInstall = platform.canInstall()
        if (!transition(UpdateState.ReadyToInstall(info, path, needsPermission = !canInstall)) { isDownloading(it, info, id) }) return
        if (canInstall) {
            store.setAwaitingPermission(null)
            installerPending = true
            platform.install(path)
        }
    }

    /** Writes the file and checks its hash; returns what went wrong, or `null` for a verified file. */
    private suspend fun downloadTo(info: UpdateInfo, path: String, id: Int): UpdateFailure? {
        val hasher = Sha256Hasher()
        var storageFailed = false
        try {
            client.prepareGet(info.apkUrl).execute { response ->
                if (!response.status.isSuccess()) error("HTTP ${response.status.value}")
                val total = response.contentLength()?.takeIf { it > 0 } ?: info.sizeBytes
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(BUFFER_SIZE)
                var received = 0L
                var shown = 0L
                val sink = try {
                    platform.openSink(path)
                } catch (e: Exception) {
                    storageFailed = true
                    throw e
                }
                try {
                    while (true) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read < 0) break
                        if (read == 0) continue
                        hasher.update(buffer, 0, read)
                        try {
                            sink.write(buffer, 0, read)
                        } catch (e: Exception) {
                            storageFailed = true
                            throw e
                        }
                        received += read
                        // The row and the sheet redraw on every change: not more often than once per percent.
                        val step = if (total != null) total / 100 else PROGRESS_STEP_BYTES
                        if (received - shown >= maxOf(step, 1L)) {
                            shown = received
                            transition(UpdateState.Downloading(info, received, total)) { isDownloading(it, info, id) }
                        }
                    }
                } finally {
                    sink.close()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { platform.delete(path) }
            return if (storageFailed) UpdateFailure.Storage else UpdateFailure.Network
        }
        if (!hashMatches(info.sha256, hasher.digestHex())) {
            runCatching { platform.delete(path) }
            return UpdateFailure.HashMismatch
        }
        return null
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
        const val PROGRESS_STEP_BYTES = 102_400L
    }
}
