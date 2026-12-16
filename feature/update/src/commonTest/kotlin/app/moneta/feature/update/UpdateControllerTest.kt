package app.moneta.feature.update

import app.moneta.core.model.common.UpdateServerAddress
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

private const val NOW = 864_000_000L
private const val MINUTE = 60_000L
private const val SERVER = "https://sync.example.invalid"
private const val MANIFEST_URL = "$SERVER/updates/android.json"
private const val APK_URL = "$SERVER/updates/moneta-0.2.1.apk"
private const val ABC_HASH = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
private const val OTHER_HASH = "0000000000000000000000000000000000000000000000000000000000000000"
private const val APK_PATH = "cache/moneta-12.apk"
private val apkBytes = "abc".encodeToByteArray()
private val newerInfo = UpdateInfo(12, "0.2.1", APK_URL, ABC_HASH, listOf("One"))
private val mismatchedInfo = newerInfo.copy(sha256 = OTHER_HASH)

private val requiredInfo = newerInfo.copy(minVersionCode = 12)

private fun manifestJson(versionCode: Int, hash: String, size: Long? = null, min: Int? = null) =
    """{"versionCode": $versionCode, "versionName": "0.2.1", "apk": "moneta-0.2.1.apk", "sha256": "$hash", """ +
        (if (size != null) """"size": $size, """ else "") + (if (min != null) """"minVersionCode": $min, """ else "") +
        """"changes": ["One"]}"""

private val fixedClock = object : Clock {
    override fun now(): Instant = Instant.fromEpochMilliseconds(NOW)
}

private class StubStore(
    var last: Long? = null,
    var cached: UpdateInfo? = null,
    var nudged: UpdateNudge? = null,
    var awaiting: Int? = null,
) : UpdateStore {
    val writes = mutableListOf<Long>()

    override suspend fun lastCheckAt(): Long? = last

    override suspend fun setLastCheckAt(epochMillis: Long) {
        writes += epochMillis
        last = epochMillis
    }

    override suspend fun available(): UpdateInfo? = cached

    override suspend fun setAvailable(info: UpdateInfo?) {
        cached = info
    }

    override suspend fun nudge(): UpdateNudge? = nudged

    override suspend fun setNudge(nudge: UpdateNudge) {
        nudged = nudge
    }

    override suspend fun awaitingPermission(): Int? = awaiting

    override suspend fun setAwaitingPermission(versionCode: Int?) {
        awaiting = versionCode
    }
}

private class StubPlatform(
    override val supported: Boolean = true,
    var canInstallFlag: Boolean = false,
    private val downloaded: Map<String, ByteArray> = emptyMap(),
) : UpdatePlatform {
    var settingsOpened = 0
    var onSinkClosed: (() -> Unit)? = null
    val installed = mutableListOf<String>()
    val deleted = mutableListOf<String>()

    override fun currentVersionCode(): Int = 11

    override fun currentVersionName(): String = "0.2.0"

    override fun apkFile(versionCode: Int): String = "cache/moneta-$versionCode.apk"

    override fun downloadedApk(versionCode: Int): String? = "cache/moneta-$versionCode.apk".takeIf { it in downloaded }

    override fun canInstall(): Boolean = canInstallFlag

    override fun openInstallPermissionSettings() {
        settingsOpened++
    }

    override fun install(path: String) {
        installed += path
    }

    override fun openSink(path: String): UpdateSink = object : UpdateSink {
        override fun write(bytes: ByteArray, offset: Int, length: Int) = Unit

        override fun close() {
            onSinkClosed?.invoke()
        }
    }

    override fun openSource(path: String): UpdateSource = object : UpdateSource {
        private var done = false

        override fun read(buffer: ByteArray): Int {
            if (done) return -1
            val bytes = downloaded.getValue(path)
            bytes.copyInto(buffer)
            done = true
            return bytes.size
        }

        override fun close() = Unit
    }

    override fun delete(path: String) {
        deleted += path
    }
}

private class Rig(
    scope: TestScope,
    val store: StubStore,
    val platform: StubPlatform,
    address: String?,
    manifestHash: String = ABC_HASH,
    manifestVersionCode: Int = 12,
    fail: Boolean = false,
    manifestStatus: HttpStatusCode = HttpStatusCode.OK,
    manifestGate: CompletableDeferred<Unit>? = null,
    apkGate: CompletableDeferred<Unit>? = null,
    manifestSize: Long? = null,
    manifestMin: Int? = null,
    apkContentLength: Long? = null,
    controllerScope: CoroutineScope = scope.backgroundScope,
    clock: Clock = fixedClock,
    // Requests on the test scheduler finish within `runCurrent`; by default the engine runs them on its own threads.
    engineDispatcher: CoroutineDispatcher? = null,
) {
    val requests = mutableListOf<String>()
    val controller: UpdateController

    init {
        val config = MockEngineConfig()
        if (engineDispatcher != null) config.dispatcher = engineDispatcher
        config.addHandler { request ->
            requests += request.url.toString()
            when {
                fail -> throw IllegalStateException("offline")
                request.url.toString() == MANIFEST_URL -> {
                    manifestGate?.await()
                    respond(manifestJson(manifestVersionCode, manifestHash, manifestSize, manifestMin), manifestStatus)
                }
                request.url.toString() == APK_URL -> {
                    apkGate?.await()
                    if (apkContentLength != null) {
                        respond(apkBytes, headers = headersOf(HttpHeaders.ContentLength, apkContentLength.toString()))
                    } else {
                        // A channel has no known length: no Content-Length header.
                        respond(ByteReadChannel(apkBytes))
                    }
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        controller = UpdateController(HttpClient(MockEngine(config)), UpdateServerAddress { address }, store, platform, clock, controllerScope)
    }
}

class UpdateControllerTest {

    @Test
    fun `WHEN start check is not due EXPECT no requests`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(NOW - 5 * MINUTE), StubPlatform(), SERVER)
        val expected = emptyList<String>()

        // Do
        rig.controller.checkOnStart()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app starts 15 minutes after last answered check EXPECT manifest requested`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(NOW - 15 * MINUTE), StubPlatform(), SERVER)
        val expected = listOf(MANIFEST_URL)

        // Do
        rig.controller.checkOnStart()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app returns 5 minutes after start check EXPECT no second request`() = runTest {
        // Prepare
        var now = NOW
        val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(now)
        }
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, clock = clock, engineDispatcher = StandardTestDispatcher(testScheduler))
        rig.controller.checkOnStart()
        now += 5 * MINUTE
        val expected = listOf(MANIFEST_URL)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app returns 15 minutes after start check EXPECT second request`() = runTest {
        // Prepare
        var now = NOW
        val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(now)
        }
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, clock = clock, engineDispatcher = StandardTestDispatcher(testScheduler))
        rig.controller.checkOnStart()
        now += 15 * MINUTE
        val expected = listOf(MANIFEST_URL, MANIFEST_URL)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server did not answer and app returns 5 minutes later EXPECT no second request`() = runTest {
        // Prepare
        var now = NOW
        val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(now)
        }
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestStatus = HttpStatusCode.InternalServerError, clock = clock, engineDispatcher = StandardTestDispatcher(testScheduler))
        rig.controller.checkOnStart()
        now += 5 * MINUTE
        val expected = listOf(MANIFEST_URL)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server did not answer and app returns 15 minutes later EXPECT second request and state Idle`() = runTest {
        // Prepare
        var now = NOW
        val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(now)
        }
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, fail = true, clock = clock, engineDispatcher = StandardTestDispatcher(testScheduler))
        rig.controller.checkOnStart()
        now += 15 * MINUTE
        val expected = listOf<Any>(listOf(MANIFEST_URL, MANIFEST_URL), UpdateState.Idle)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = listOf(rig.requests, rig.controller.state.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN clock set back before app returns EXPECT second request`() = runTest {
        // Prepare
        var now = NOW
        val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(now)
        }
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, clock = clock, engineDispatcher = StandardTestDispatcher(testScheduler))
        rig.controller.checkOnStart()
        now -= 60 * MINUTE
        val expected = listOf(MANIFEST_URL, MANIFEST_URL)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app returns before start check EXPECT no requests`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, engineDispatcher = StandardTestDispatcher(testScheduler))
        val expected = emptyList<String>()

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN return check finds new version EXPECT auto Available, dot and nudge`() = runTest {
        // Prepare
        var now = NOW
        val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(now)
        }
        val rig = Rig(this, StubStore(last = NOW - 5 * MINUTE), StubPlatform(), SERVER, clock = clock, engineDispatcher = StandardTestDispatcher(testScheduler))
        rig.controller.checkOnStart()
        now += 15 * MINUTE
        val expected = listOf<Any?>(UpdateState.Available(newerInfo, true), true, newerInfo)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = listOf(rig.controller.state.value, rig.controller.hasUpdate.value, rig.controller.nudge.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start check is cancelled before the answer EXPECT next start check requests again`() = runTest {
        // Prepare
        val gate = CompletableDeferred<Unit>()
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestGate = gate, engineDispatcher = StandardTestDispatcher(testScheduler))
        val start = launch { rig.controller.checkOnStart() }
        runCurrent()
        start.cancel()
        runCurrent()
        gate.complete(Unit)
        val expected = listOf(MANIFEST_URL, MANIFEST_URL)

        // Do
        rig.controller.checkOnStart()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app returns to a downloaded version EXPECT ReadyToInstall kept after the return check`() = runTest {
        // Prepare
        var now = NOW
        val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(now)
        }
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, clock = clock, engineDispatcher = StandardTestDispatcher(testScheduler))
        rig.controller.checkOnStart()
        rig.controller.update()
        runCurrent()
        now += 15 * MINUTE
        val expected = listOf<Any>(UpdateState.ReadyToInstall(newerInfo, APK_PATH, needsPermission = true), listOf(MANIFEST_URL, APK_URL, MANIFEST_URL))

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = listOf(rig.controller.state.value, rig.requests)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start check is due and version is newer EXPECT auto Available, check time and cache saved, manifest requested`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER)
        val expected = listOf<Any?>(UpdateState.Available(newerInfo, true), listOf(NOW), newerInfo, listOf(MANIFEST_URL))

        // Do
        rig.controller.checkOnStart()
        val actual = listOf(rig.controller.state.value, rig.store.writes, rig.store.cached, rig.requests)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start check finds same version EXPECT Idle and check time saved`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestVersionCode = 11)
        val expected = listOf<Any>(UpdateState.Idle, listOf(NOW))

        // Do
        rig.controller.checkOnStart()
        val actual = listOf(rig.controller.state.value, rig.store.writes)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start check hits network error EXPECT Idle and check time not saved`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, fail = true)
        val expected = listOf<Any>(UpdateState.Idle, emptyList<Long>())

        // Do
        rig.controller.checkOnStart()
        val actual = listOf(rig.controller.state.value, rig.store.writes)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start check has no server address EXPECT no requests`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), null)
        val expected = emptyList<String>()

        // Do
        rig.controller.checkOnStart()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN platform does not support updates EXPECT no requests`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(supported = false), SERVER)
        val expected = emptyList<String>()

        // Do
        rig.controller.checkOnStart()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual check finds same version within a day EXPECT UpToDate`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(NOW - 1_000), StubPlatform(), SERVER, manifestVersionCode = 11)
        val expected = UpdateState.UpToDate

        // Do
        rig.controller.checkNow()
        val actual = rig.controller.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual check has no server address EXPECT CheckFailed NoServer`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), null)
        val expected = UpdateState.CheckFailed(UpdateFailure.NoServer)

        // Do
        rig.controller.checkNow()
        val actual = rig.controller.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual check hits network error EXPECT CheckFailed Network`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, fail = true)
        val expected = UpdateState.CheckFailed(UpdateFailure.Network)

        // Do
        rig.controller.checkNow()
        val actual = rig.controller.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manifest is missing on server EXPECT Idle and check time saved`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestStatus = HttpStatusCode.NotFound)
        val expected = listOf<Any>(UpdateState.Idle, listOf(NOW))

        // Do
        rig.controller.checkOnStart()
        val actual = listOf(rig.controller.state.value, rig.store.writes)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server answers 500 EXPECT Idle and check time not saved`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestStatus = HttpStatusCode.InternalServerError)
        val expected = listOf<Any>(UpdateState.Idle, emptyList<Long>())

        // Do
        rig.controller.checkOnStart()
        val actual = listOf(rig.controller.state.value, rig.store.writes)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN manual check answered EXPECT check time saved and published`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER)
        val expected = listOf<Any?>(listOf(NOW), NOW)

        // Do
        rig.controller.checkNow()
        val actual = listOf(rig.store.writes, rig.controller.lastCheckAt.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start check runs while manual check is in flight EXPECT single request and manual result kept`() = runTest {
        // Prepare
        val gate = CompletableDeferred<Unit>()
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestGate = gate)
        val expected = listOf<Any>(listOf(MANIFEST_URL), UpdateState.Available(newerInfo, false))

        // Do
        val manual = launch { rig.controller.checkNow() }
        runCurrent()
        rig.controller.checkOnStart()
        gate.complete(Unit)
        manual.join()
        val actual = listOf(rig.requests, rig.controller.state.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cached version is newer and start check is not due EXPECT Available from cache without requests`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(last = NOW - 1_000, cached = newerInfo), StubPlatform(), SERVER)
        val expected = listOf<Any>(UpdateState.Available(newerInfo, true), emptyList<String>())

        // Do
        rig.controller.checkOnStart()
        val actual = listOf(rig.controller.state.value, rig.requests)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cached version is already installed EXPECT cache cleared`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(last = NOW - 1_000, cached = newerInfo.copy(versionCode = 11)), StubPlatform(), SERVER)
        val expected = listOf<Any?>(UpdateState.Idle, null)

        // Do
        rig.controller.checkOnStart()
        val actual = listOf(rig.controller.state.value, rig.store.cached)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cached version has a verified file without permission EXPECT ReadyToInstall with needsPermission`() = runTest {
        // Prepare
        val platform = StubPlatform(downloaded = mapOf(APK_PATH to apkBytes))
        val rig = Rig(this, StubStore(last = NOW - 1_000, cached = newerInfo), platform, SERVER)
        val expected = UpdateState.ReadyToInstall(newerInfo, APK_PATH, needsPermission = true)

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cached version has a corrupted file EXPECT file deleted and Available`() = runTest {
        // Prepare
        val platform = StubPlatform(downloaded = mapOf(APK_PATH to apkBytes))
        val rig = Rig(this, StubStore(last = NOW - 1_000, cached = mismatchedInfo), platform, SERVER)
        val expected = listOf<Any>(UpdateState.Available(mismatchedInfo, true), listOf(APK_PATH))

        // Do
        rig.controller.checkOnStart()
        val actual = listOf(rig.controller.state.value, platform.deleted)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN process restarted after permission was granted EXPECT installer started and flag cleared`() = runTest {
        // Prepare
        val platform = StubPlatform(canInstallFlag = true, downloaded = mapOf(APK_PATH to apkBytes))
        val rig = Rig(this, StubStore(last = NOW - 1_000, cached = newerInfo, awaiting = 12), platform, SERVER)
        val expected = listOf<Any?>(listOf(APK_PATH), null)

        // Do
        rig.controller.checkOnStart()
        val actual = listOf(platform.installed, rig.store.awaiting)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN process restarted and permission is still missing EXPECT sheet opened`() = runTest {
        // Prepare
        val platform = StubPlatform(canInstallFlag = false, downloaded = mapOf(APK_PATH to apkBytes))
        val rig = Rig(this, StubStore(last = NOW - 1_000, cached = newerInfo, awaiting = 12), platform, SERVER)
        val expected = true

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.sheetVisible.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN new version found and no reminder was shown EXPECT nudge`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER)
        val expected = newerInfo

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.nudge.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reminder for this version was shown today EXPECT no nudge`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(nudged = UpdateNudge(12, NOW - 1_000)), StubPlatform(), SERVER)
        val expected: UpdateInfo? = null

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.nudge.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN later pressed EXPECT reminder postponed, sheet closed and dot kept`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER)
        rig.controller.checkNow()
        rig.controller.openSheet()
        val expected = listOf<Any?>(UpdateNudge(12, NOW), false, null, true)

        // Do
        rig.controller.later()
        runCurrent()
        val actual = listOf(rig.store.nudged, rig.controller.sheetVisible.value, rig.controller.nudge.value, rig.controller.hasUpdate.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row clicked while version is available EXPECT sheet opened without request`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(last = NOW - 1_000, cached = newerInfo), StubPlatform(), SERVER)
        rig.controller.checkOnStart()
        val expected = listOf<Any>(true, emptyList<String>())

        // Do
        rig.controller.onRowClick()
        val actual = listOf(rig.controller.sheetVisible.value, rig.requests)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row clicked while idle EXPECT manual check`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER)
        val expected = UpdateState.Available(newerInfo, false)

        // Do
        rig.controller.onRowClick()
        val actual = rig.controller.state.first { it is UpdateState.Available }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN downloaded file hash differs EXPECT DownloadFailed HashMismatch and file deleted`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestHash = OTHER_HASH)
        val expected = listOf<Any>(UpdateState.DownloadFailed(mismatchedInfo, UpdateFailure.HashMismatch), listOf(APK_PATH))

        // Do
        rig.controller.checkNow()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.DownloadFailed }
        val actual = listOf(rig.controller.state.value, rig.platform.deleted)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN downloaded file is verified without permission EXPECT ReadyToInstall needsPermission and no flag yet`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(canInstallFlag = false), SERVER)
        val expected = listOf<Any?>(UpdateState.ReadyToInstall(newerInfo, APK_PATH, true), null, emptyList<String>())

        // Do
        rig.controller.checkNow()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        val actual = listOf(rig.controller.state.value, rig.store.awaiting, rig.platform.installed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN downloaded file is verified with permission EXPECT installer started`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(canInstallFlag = true), SERVER)
        val expected = listOf<Any>(UpdateState.ReadyToInstall(newerInfo, APK_PATH, false), listOf(APK_PATH))

        // Do
        rig.controller.checkNow()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        runCurrent()
        val actual = listOf(rig.controller.state.value, rig.platform.installed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN apk request fails EXPECT DownloadFailed Network`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(last = NOW - 1_000, cached = newerInfo), StubPlatform(), SERVER, fail = true)
        rig.controller.checkOnStart()
        val expected = UpdateState.DownloadFailed(newerInfo, UpdateFailure.Network)

        // Do
        rig.controller.update()
        val actual = rig.controller.state.first { it is UpdateState.DownloadFailed }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN download cancelled by user EXPECT Available, file deleted and sheet kept`() = runTest {
        // Prepare
        val gate = CompletableDeferred<Unit>()
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, apkGate = gate)
        rig.controller.checkNow()
        rig.controller.openSheet()
        val expected = listOf<Any>(UpdateState.Available(newerInfo, false), listOf(APK_PATH), true)

        // Do
        rig.controller.update()
        runCurrent()
        rig.controller.cancelDownload()
        runCurrent()
        val actual = listOf(rig.controller.state.value, rig.platform.deleted, rig.controller.sheetVisible.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN controller scope cancelled during download EXPECT Available restored`() = runTest {
        // Prepare
        val gate = CompletableDeferred<Unit>()
        val own = CoroutineScope(StandardTestDispatcher(testScheduler))
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, apkGate = gate, controllerScope = own)
        rig.controller.checkNow()
        val expected = UpdateState.Available(newerInfo, false)

        // Do
        rig.controller.update()
        runCurrent()
        own.cancel()
        val actual = rig.controller.state.first { it is UpdateState.Available }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN download failed and closed EXPECT Available and sheet hidden`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestHash = OTHER_HASH)
        rig.controller.checkNow()
        rig.controller.openSheet()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.DownloadFailed }
        val expected = listOf<Any>(UpdateState.Available(mismatchedInfo, false), false)

        // Do
        rig.controller.closeFailure()
        val actual = listOf(rig.controller.state.value, rig.controller.sheetVisible.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN permission granted and app resumed with open sheet EXPECT installer started and flag cleared`() = runTest {
        // Prepare
        val platform = StubPlatform(canInstallFlag = false)
        val rig = Rig(this, StubStore(), platform, SERVER)
        rig.controller.checkNow()
        rig.controller.openSheet()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        platform.canInstallFlag = true
        val expected = listOf<Any?>(listOf(APK_PATH), null)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = listOf(platform.installed, rig.store.awaiting)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app resumed without permission EXPECT installer not started`() = runTest {
        // Prepare
        val platform = StubPlatform(canInstallFlag = false)
        val rig = Rig(this, StubStore(), platform, SERVER)
        rig.controller.checkNow()
        rig.controller.openSheet()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        val expected = emptyList<String>()

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = platform.installed

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start check hits network error with a cached version EXPECT cached Available kept`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(cached = newerInfo), StubPlatform(), SERVER, fail = true)
        val expected = UpdateState.Available(newerInfo, true)

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.state.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN download finishes with Content-Length EXPECT last progress from the header`() = runTest {
        // Prepare
        val platform = StubPlatform()
        val rig = Rig(this, StubStore(), platform, SERVER, apkContentLength = 3)
        val seen = mutableListOf<UpdateState>()
        platform.onSinkClosed = { seen += rig.controller.state.value }
        val expected = listOf<UpdateState>(UpdateState.Downloading(newerInfo, 3, 3))

        // Do
        rig.controller.checkNow()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        val actual = seen

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN download has no Content-Length EXPECT total from the manifest size`() = runTest {
        // Prepare
        val platform = StubPlatform()
        val rig = Rig(this, StubStore(), platform, SERVER, manifestSize = 100)
        val seen = mutableListOf<UpdateState>()
        platform.onSinkClosed = { seen += rig.controller.state.value }
        val expected = listOf<UpdateState>(UpdateState.Downloading(newerInfo.copy(sizeBytes = 100), 3, 100))

        // Do
        rig.controller.checkNow()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        val actual = seen

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN snackbar shown EXPECT reminder saved and nudge cleared`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER)
        rig.controller.checkOnStart()
        val expected = listOf<Any?>(UpdateNudge(12, NOW), null)

        // Do
        rig.controller.onNudgeShown(newerInfo)
        runCurrent()
        val actual = listOf(rig.store.nudged, rig.controller.nudge.value)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN row clicked while checking EXPECT nothing happens`() = runTest {
        // Prepare
        val gate = CompletableDeferred<Unit>()
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestGate = gate)
        val expected = listOf<Any>(listOf(MANIFEST_URL), false)

        // Do
        val manual = launch { rig.controller.checkNow() }
        runCurrent()
        rig.controller.onRowClick()
        runCurrent()
        val actual = listOf(rig.requests, rig.controller.sheetVisible.value)
        gate.complete(Unit)
        manual.join()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN update pressed on a downloaded file EXPECT installer started without new requests`() = runTest {
        // Prepare
        val platform = StubPlatform(canInstallFlag = false)
        val rig = Rig(this, StubStore(), platform, SERVER)
        rig.controller.checkNow()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        platform.canInstallFlag = true
        val expected = listOf<Any>(listOf(MANIFEST_URL, APK_URL), listOf(APK_PATH))

        // Do
        rig.controller.update()
        runCurrent()
        val actual = listOf(rig.requests, platform.installed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN user goes to settings EXPECT waiting flag saved, and it is cleared when the sheet is hidden`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(canInstallFlag = false), SERVER)
        rig.controller.checkNow()
        rig.controller.openSheet()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        val expected = listOf<Any?>(12, 1, null)

        // Do
        rig.controller.openPermissionSettings()
        runCurrent()
        val saved = rig.store.awaiting
        rig.controller.hideSheet()
        runCurrent()
        val actual = listOf(saved, rig.platform.settingsOpened, rig.store.awaiting)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN later pressed after going to settings EXPECT waiting flag cleared`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(awaiting = 12), StubPlatform(), SERVER)
        rig.controller.checkNow()
        val expected: Int? = null

        // Do
        rig.controller.later()
        runCurrent()
        val actual = rig.store.awaiting

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN version is installed and its file remains EXPECT file deleted`() = runTest {
        // Prepare
        val installedPath = "cache/moneta-11.apk"
        val platform = StubPlatform(downloaded = mapOf(installedPath to apkBytes))
        val rig = Rig(this, StubStore(last = NOW - 1_000, cached = newerInfo.copy(versionCode = 11)), platform, SERVER)
        val expected = listOf(installedPath)

        // Do
        rig.controller.checkOnStart()
        val actual = platform.deleted

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN file was ready in the background and app resumed EXPECT installer started again`() = runTest {
        // Prepare
        val platform = StubPlatform(canInstallFlag = true)
        val rig = Rig(this, StubStore(), platform, SERVER)
        rig.controller.checkNow()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        runCurrent()
        val expected = listOf(APK_PATH, APK_PATH)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = platform.installed

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN installer was shown and app resumed EXPECT installer not started again`() = runTest {
        // Prepare
        val platform = StubPlatform(canInstallFlag = true)
        val rig = Rig(this, StubStore(), platform, SERVER)
        rig.controller.checkNow()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        runCurrent()
        val expected = listOf(APK_PATH)

        // Do
        rig.controller.onPaused()
        rig.controller.onResumed()
        runCurrent()
        val actual = platform.installed

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN update pressed on a downloaded file without permission EXPECT permission page and installer not started`() = runTest {
        // Prepare
        val platform = StubPlatform(canInstallFlag = false)
        val rig = Rig(this, StubStore(), platform, SERVER)
        rig.controller.checkNow()
        rig.controller.update()
        rig.controller.state.first { it is UpdateState.ReadyToInstall }
        val expected = listOf<Any?>(UpdateState.ReadyToInstall(newerInfo, APK_PATH, true), UpdateSheetPage.Permission, emptyList<String>())

        // Do
        rig.controller.update()
        runCurrent()
        val actual = listOf(rig.controller.state.value, sheetPage(rig.controller.state.value), platform.installed)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start check finds minimum above installed version EXPECT required`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestMin = 12)
        val expected = true

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.required.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN start check finds newer version without minimum EXPECT not required`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER)
        val expected = false

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.required.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN offline with a stored required version EXPECT required`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(cached = requiredInfo), StubPlatform(), SERVER, fail = true)
        val expected = true

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.required.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN offline and no answer was ever stored EXPECT not required`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, fail = true)
        val expected = false

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.required.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked and manifest is gone from server EXPECT unblocked and cache cleared`() = runTest {
        // Prepare
        val store = StubStore(cached = requiredInfo)
        val rig = Rig(this, store, StubPlatform(), SERVER, manifestStatus = HttpStatusCode.NotFound)
        val expected = false to null

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.required.value to store.cached

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked and start check is not due by time EXPECT manifest requested anyway`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(NOW - MINUTE, cached = requiredInfo), StubPlatform(), SERVER, manifestMin = 12)
        val expected = listOf(MANIFEST_URL)

        // Do
        rig.controller.checkOnStart()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked and app returns a minute later EXPECT second request`() = runTest {
        // Prepare
        var now = NOW
        val clock = object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(now)
        }
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestMin = 12, clock = clock, engineDispatcher = StandardTestDispatcher(testScheduler))
        rig.controller.checkOnStart()
        now += MINUTE
        val expected = listOf(MANIFEST_URL, MANIFEST_URL)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked EXPECT no reminder snackbar`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, manifestMin = 12)
        val expected: UpdateInfo? = null

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.nudge.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stored answer requires a newer version EXPECT sync blocked without a check`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(cached = requiredInfo), StubPlatform(), SERVER)
        val expected = true to emptyList<String>()

        // Do
        val actual = rig.controller.blocksSync() to rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN stored version has no minimum EXPECT sync not blocked`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(cached = newerInfo), StubPlatform(), SERVER)
        val expected = false

        // Do
        val actual = rig.controller.blocksSync()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN platform does not support updates EXPECT not required from the start`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(cached = requiredInfo), StubPlatform(supported = false), SERVER)
        val expected = false to false

        // Do
        val actual = rig.controller.required.value to rig.controller.blocksSync()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync server refuses the version after start EXPECT manifest requested without the limit`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(), StubPlatform(), SERVER, engineDispatcher = StandardTestDispatcher(testScheduler))
        rig.controller.checkOnStart()
        val expected = listOf(MANIFEST_URL, MANIFEST_URL)

        // Do
        rig.controller.onServerOutdated()
        runCurrent()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync server refuses the version before start EXPECT start check goes to the network`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(NOW - MINUTE), StubPlatform(), SERVER)
        rig.controller.onServerOutdated()
        val expected = listOf(MANIFEST_URL)

        // Do
        rig.controller.checkOnStart()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked, permission granted and app resumed EXPECT installer started without the sheet`() = runTest {
        // Prepare
        val platform = StubPlatform(downloaded = mapOf(APK_PATH to apkBytes))
        val rig = Rig(this, StubStore(NOW - MINUTE, cached = requiredInfo), platform, null)
        rig.controller.checkOnStart()
        platform.canInstallFlag = true
        val expected = listOf(APK_PATH)

        // Do
        rig.controller.onResumed()
        runCurrent()
        val actual = platform.installed

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked and server publishes the version without minimum EXPECT unblocked`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(cached = requiredInfo), StubPlatform(), SERVER)
        val expected = false

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.required.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked and server publishes the installed version EXPECT unblocked`() = runTest {
        // Prepare
        val rig = Rig(this, StubStore(cached = requiredInfo), StubPlatform(), SERVER, manifestVersionCode = 11)
        val expected = false

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.required.value

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN downloaded version is below the new minimum EXPECT new version offered and old file deleted`() = runTest {
        // Prepare
        val platform = StubPlatform(downloaded = mapOf(APK_PATH to apkBytes))
        val rig = Rig(this, StubStore(cached = newerInfo), platform, SERVER, manifestVersionCode = 13, manifestMin = 13)
        val required = UpdateInfo(13, "0.2.1", APK_URL, ABC_HASH, listOf("One"), minVersionCode = 13)
        val expected: Pair<UpdateState, List<String>> = UpdateState.Available(required, auto = true) to listOf(APK_PATH)

        // Do
        rig.controller.checkOnStart()
        val actual = rig.controller.state.value to platform.deleted

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync server refuses the version at the end of the start check EXPECT manifest requested after it`() = runTest {
        // Prepare
        val manifestGate = CompletableDeferred<Unit>()
        val rig = Rig(this, StubStore(cached = newerInfo), StubPlatform(), SERVER, manifestGate = manifestGate, engineDispatcher = StandardTestDispatcher(testScheduler))
        val start = launch { rig.controller.checkOnStart() }
        runCurrent()
        rig.controller.onServerOutdated()
        manifestGate.complete(Unit)
        start.join()
        val expected = listOf(MANIFEST_URL, MANIFEST_URL)

        // Do
        runCurrent()
        val actual = rig.requests

        // Check
        assertEquals(expected, actual)
    }
}
