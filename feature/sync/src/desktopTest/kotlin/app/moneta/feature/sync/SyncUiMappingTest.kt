package app.moneta.feature.sync

import app.moneta.core.model.common.JoinLink
import app.moneta.core.model.common.RowTone
import app.moneta.core.model.common.SyncSummaryLine
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.DeviceDto
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.MemberDto
import app.moneta.sync.protocol.api.Role
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val zone = TimeZone.of("Asia/Yerevan")
private val now = Instant.parse("2026-12-02T10:00:00Z")

private val family = FamilyResponse(
    familyId = "f",
    name = "Леоновы",
    members = listOf(
        MemberDto("m2", "Аня", Role.MEMBER, createdAt = 20),
        MemberDto("m1", "Никита", Role.OWNER, createdAt = 10),
    ),
    devices = listOf(
        DeviceDto("d3", "m1", "Старый телефон", createdAt = 5, revokedAt = 30),
        DeviceDto("d1", "m1", "Компьютер", createdAt = 11),
        DeviceDto("d2", "m2", "Pixel", createdAt = 21, lastSeenAt = 40),
    ),
    currentDeviceId = "d1",
)

private fun connected(role: Role?, deviceId: String = "d1", problem: SyncProblem? = null, rejected: Long = 0) =
    SyncStatus.Connected(
        familyName = "Леоновы",
        role = role,
        deviceId = deviceId,
        lastSyncAt = null,
        pending = 0,
        running = false,
        problem = problem,
        rejected = rejected,
    )

private val claudeOfComputer = DeviceDto("a1", "m1", "Claude", createdAt = 30, kind = DeviceKinds.AI, approvedBy = "d1")

private val familyWithWebTab = family.copy(
    devices = family.devices + listOf(
        DeviceDto("d4", "m2", "Chrome · macOS", createdAt = 22, kind = DeviceKinds.WEB),
        DeviceDto("d5", "m1", "Safari · macOS", createdAt = 23, kind = DeviceKinds.WEB),
    ),
)

class SyncUiMappingTest {

    @Test
    fun `WHEN a member with a web tab looks at the family EXPECT only its own other devices revocable`() {
        // Prepare
        val status = connected(Role.MEMBER, deviceId = "d2")

        // Do
        val screen = screenState(status, familyWithWebTab) as SyncScreenState.Connected

        // Check
        val actual = screen.members.map { m -> m.name to m.devices.map { it.id to it.canRevoke } }
        val expected = listOf(
            "Никита" to listOf("d1" to false, "d5" to false, "d3" to false),
            "Аня" to listOf("d2" to false, "d4" to true),
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a web tab is revoked EXPECT it is hidden and a revoked phone stays`() {
        // Prepare
        val status = connected(Role.OWNER)
        val revokedTab = DeviceDto("d6", "m1", "Edge · Windows", createdAt = 24, revokedAt = 50, kind = DeviceKinds.WEB)

        // Do
        val screen = screenState(status, familyWithWebTab.copy(devices = familyWithWebTab.devices + revokedTab)) as SyncScreenState.Connected

        // Check
        val actual = screen.members.first { it.name == "Никита" }.devices.map { it.id }
        val expected = listOf("d1", "d5", "d3")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN devices are shown EXPECT each with the day it joined`() {
        // Prepare
        val status = connected(Role.OWNER)

        // Do
        val screen = screenState(status, family) as SyncScreenState.Connected

        // Check
        val actual = screen.members.flatMap { it.devices }.map { it.id to it.createdAt }
        val expected = listOf("d1" to 11L, "d3" to 5L, "d2" to 21L)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an owner web tab looks at its own line EXPECT the day it signed in and only leaving`() {
        // Prepare
        val screen = screenState(connected(Role.OWNER, deviceId = "d5"), familyWithWebTab, tab = true) as SyncScreenState.Connected

        // Do
        val actual = ownDeviceLine(screen, tab = true, now, zone)

        // Check
        val expected = OwnDeviceLine("Этот браузер", "Вход выполнен 1 января 1970 кодом с телефона", invite = false, leave = "Выйти")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the members are not loaded in a web tab EXPECT the line without the day`() {
        // Prepare
        val screen = screenState(connected(Role.MEMBER), null, tab = true) as SyncScreenState.Connected

        // Do
        val actual = ownDeviceLine(screen, tab = true, now, zone)

        // Check
        val expected = OwnDeviceLine("Этот браузер", "Вход выполнен кодом с телефона", invite = false, leave = "Выйти")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN apps look at their own line EXPECT inviting for the owner only`() {
        // Prepare
        val screens = listOf(Role.OWNER, Role.MEMBER).map { screenState(connected(it), family, tab = false) as SyncScreenState.Connected }

        // Do
        val actual = screens.map { ownDeviceLine(it, tab = false, now, zone) }

        // Check
        val expected = listOf(
            OwnDeviceLine("Это устройство", "Компьютер", invite = true, leave = "Выйти из семьи"),
            OwnDeviceLine("Это устройство", "Компьютер", invite = false, leave = "Выйти из семьи"),
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the assistants recorded operations EXPECT the note to count them`() {
        // Prepare
        val month = YearMonth(2026, 12)

        // Do
        val actual = listOf(0, 1, 3).map { assistantNote(it, month, tab = false) }

        // Check
        val start = "Claude и Gemini видят и меняют данные семьи. Операции, которые они записали, помечены «ai»"
        val expected = listOf("$start.", "$start: 1 операция в декабре.", "$start: 3 операции в декабре.")
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the note is shown in a web tab EXPECT it to send to the phone`() {
        // Prepare
        val month = YearMonth(2026, 12)

        // Do
        val actual = assistantNote(0, month, tab = true)

        // Check
        val expected = "Claude и Gemini видят и меняют данные семьи. Операции, которые они записали, помечены «ai». " +
            "Подключить помощника или отозвать доступ можно только с телефона: " +
            "«Ещё» → «Подключить Claude или Gemini» и «Синхронизация»."
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an action failed and the network is back EXPECT the line to tell the real status`() {
        // Prepare
        val screen = screenState(connected(Role.OWNER), family, tab = false) as SyncScreenState.Connected
        val state = SyncUiState(screen = screen, error = NO_CONNECTION)

        // Do
        val actual = familySyncLine(state.screen as SyncScreenState.Connected, now, zone)

        // Check
        val expected = SyncLine("Ещё не синхронизировалось", alert = false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a retry runs after a lost connection EXPECT the line to keep the problem and the count`() {
        // Prepare
        val status = connected(Role.OWNER, problem = SyncProblem.Network(null)).copy(pending = 3)

        // Do
        val actual = listOf(true, false).flatMap { tab ->
            listOf(false, true).map { running ->
                familySyncLine(screenState(status.copy(running = running), family, tab) as SyncScreenState.Connected, now, zone)
            }
        }

        // Check
        val inTab = SyncLine("Нет связи. Не отправлено правок: 3. Не закрывайте вкладку", alert = true)
        val inApp = SyncLine("Нет связи с сервером. В очереди: 3", alert = true)
        val expected = listOf(inTab, inTab, inApp, inApp)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused EXPECT the line red with their count`() {
        // Prepare
        val status = connected(Role.OWNER, rejected = 2)

        // Do
        val actual = familySyncLine(screenState(status, family, tab = false) as SyncScreenState.Connected, now, zone)

        // Check
        val expected = SyncLine("Сервер не принял правок: 2", alert = true)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a web tab has not synced yet EXPECT the subtitle says it is the web version`() {
        // Prepare
        val device = DeviceUi("d4", "Chrome · macOS", isCurrent = false, revoked = false, lastSeenAt = null, canRevoke = true, isWeb = true)

        // Do
        val actual = deviceSubtitle(device, now, zone)

        // Check
        val expected = "веб-версия · ещё не подключалось"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a Claude connection is revoked EXPECT it is hidden and the active one is marked`() {
        // Prepare
        val status = connected(Role.OWNER)
        val devices = family.devices + listOf(
            DeviceDto("d7", "m1", "Claude", createdAt = 25, kind = DeviceKinds.AI),
            DeviceDto("d8", "m1", "Claude", createdAt = 26, revokedAt = 50, kind = DeviceKinds.AI),
        )

        // Do
        val screen = screenState(status, family.copy(devices = devices)) as SyncScreenState.Connected

        // Check
        val actual = screen.members.first { it.name == "Никита" }.devices.map { it.id to it.isAi }
        val expected = listOf("d1" to false, "d7" to true, "d3" to false)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a device has an unknown kind EXPECT it is shown as an ordinary one among the others`() {
        // Prepare
        val status = connected(Role.OWNER)
        val unknown = DeviceDto("d9", "m2", "Часы", createdAt = 27, kind = "watch")
        val expected = DeviceUi("d9", "Часы", isCurrent = false, revoked = false, lastSeenAt = null, canRevoke = true, createdAt = 27)

        // Do
        val screen = screenState(status, family.copy(devices = family.devices + unknown)) as SyncScreenState.Connected

        // Check
        val actual = screen.members.first { it.name == "Аня" }.devices.last()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a Claude connection is shown EXPECT the subtitle says it is an assistant`() {
        // Prepare
        val device = DeviceUi("d7", "Claude", isCurrent = false, revoked = false, lastSeenAt = null, canRevoke = true, isAi = true)

        // Do
        val actual = deviceSubtitle(device, now, zone)

        // Check
        val expected = "ассистент · ещё не подключалось"
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a Claude connection is revoked by hand EXPECT the warning about losing access`() {
        // Prepare
        val device = DeviceUi("d7", "Claude", isCurrent = false, revoked = false, lastSeenAt = null, canRevoke = true, isAi = true)

        // Do
        val actual = revokeText(device)

        // Check
        val expected = "Claude сразу потеряет доступ к данным семьи. Чтобы вернуть его, подключите заново."
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a Gemini connection is revoked by hand EXPECT the warning names Gemini`() {
        // Prepare
        val device = DeviceUi("d7", "Gemini", isCurrent = false, revoked = false, lastSeenAt = null, canRevoke = true, isAi = true)

        // Do
        val actual = revokeText(device)

        // Check
        val expected = "Gemini сразу потеряет доступ к данным семьи. Чтобы вернуть его, подключите заново."
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a device approved one Claude connection EXPECT it is counted`() {
        // Prepare
        val devices = family.devices + claudeOfComputer

        // Do
        val screen = screenState(connected(Role.OWNER), family.copy(devices = devices)) as SyncScreenState.Connected

        // Check
        val actual = screen.members.flatMap { it.devices }.first { it.id == "d1" }.assistants
        assertEquals(listOf("Claude"), actual)
    }

    @Test
    fun `WHEN a device approved two Claude connections EXPECT both counted`() {
        // Prepare
        val devices = family.devices + claudeOfComputer + claudeOfComputer.copy(id = "a2")

        // Do
        val screen = screenState(connected(Role.OWNER), family.copy(devices = devices)) as SyncScreenState.Connected

        // Check
        val actual = screen.members.flatMap { it.devices }.first { it.id == "d1" }.assistants
        assertEquals(listOf("Claude", "Claude"), actual)
    }

    @Test
    fun `WHEN the Claude connection is revoked EXPECT it is not counted`() {
        // Prepare
        val devices = family.devices + claudeOfComputer.copy(revokedAt = 50)

        // Do
        val screen = screenState(connected(Role.OWNER), family.copy(devices = devices)) as SyncScreenState.Connected

        // Check
        val actual = screen.members.flatMap { it.devices }.first { it.id == "d1" }.assistants
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN the Claude connection was approved on another phone EXPECT it is not counted`() {
        // Prepare
        val devices = family.devices + claudeOfComputer.copy(approvedBy = "d2")

        // Do
        val screen = screenState(connected(Role.OWNER), family.copy(devices = devices)) as SyncScreenState.Connected

        // Check
        val actual = screen.members.flatMap { it.devices }.first { it.id == "d1" }.assistants
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN a web tab was approved by the device EXPECT it is not counted`() {
        // Prepare
        val devices = family.devices + claudeOfComputer.copy(kind = DeviceKinds.WEB)

        // Do
        val screen = screenState(connected(Role.OWNER), family.copy(devices = devices)) as SyncScreenState.Connected

        // Check
        val actual = screen.members.flatMap { it.devices }.first { it.id == "d1" }.assistants
        assertEquals(emptyList(), actual)
    }

    @Test
    fun `WHEN a phone without Claude is revoked EXPECT the usual warning`() {
        // Prepare
        val device = DeviceUi("d1", "Pixel", isCurrent = false, revoked = false, lastSeenAt = null, canRevoke = true, assistants = emptyList())

        // Do
        val actual = revokeText(device)

        // Check
        val expected = "Устройство перестанет получать и отправлять изменения семьи. Данные на нём останутся."
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone with a Claude connection is revoked EXPECT Claude is mentioned`() {
        // Prepare
        val device = DeviceUi("d1", "Pixel", isCurrent = false, revoked = false, lastSeenAt = null, canRevoke = true, assistants = listOf("Claude"))

        // Do
        val actual = revokeText(device)

        // Check
        val expected = "Устройство перестанет получать и отправлять изменения семьи. Данные на нём останутся. " +
            "Вместе с ним отключится Claude, который подключили с этого устройства."
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a phone with several assistants is revoked EXPECT all of them named`() {
        // Prepare
        val device = DeviceUi("d1", "Pixel", isCurrent = false, revoked = false, lastSeenAt = null, canRevoke = true, assistants = listOf("Claude", "Gemini", "Claude"))

        // Do
        val actual = revokeText(device)

        // Check
        val expected = "Устройство перестанет получать и отправлять изменения семьи. Данные на нём останутся. " +
            "Вместе с ним отключатся помощники, которых подключили с этого устройства: Claude (2), Gemini."
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN leaving with a Gemini connection EXPECT Gemini is mentioned`() {
        // Prepare
        val connections = listOf("Gemini")

        // Do
        val actual = leaveDialogTexts(tab = false, pending = 0, assistants = connections).text

        // Check
        val expected = "Синхронизация остановится. Данные останутся на этом устройстве, но изменения больше не будут " +
            "отправляться. Вернуться можно только по новому коду — с заменой данных. " +
            "Gemini, который подключили с этого устройства, тоже отключится."
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN leaving with several assistants EXPECT all of them named`() {
        // Prepare
        val connections = listOf("Claude", "Gemini")

        // Do
        val actual = leaveDialogTexts(tab = false, pending = 0, assistants = connections).text

        // Check
        val expected = "Синхронизация остановится. Данные останутся на этом устройстве, но изменения больше не будут " +
            "отправляться. Вернуться можно только по новому коду — с заменой данных. " +
            "Помощники, которых подключили с этого устройства, тоже отключатся: Claude, Gemini."
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN owner looks at the family EXPECT owners first and only other active devices revocable`() {
        // Prepare
        val status = connected(Role.OWNER)

        // Do
        val screen = screenState(status, family) as SyncScreenState.Connected

        // Check
        val actual = screen.members.map { m -> m.name to m.devices.map { it.id to it.canRevoke } }
        val expected = listOf(
            "Никита" to listOf("d1" to false, "d3" to false),
            "Аня" to listOf("d2" to true),
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN member looks at the family EXPECT nothing revocable`() {
        // Prepare
        val status = connected(Role.MEMBER, deviceId = "d2")

        // Do
        val screen = screenState(status, family) as SyncScreenState.Connected

        // Check
        val actual = screen.members.flatMap { it.devices }.any { it.canRevoke }
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN an owner web tab looks at the family EXPECT nothing revocable`() {
        // Prepare
        val currentDeviceId = "d5"

        // Do
        val actual = members(familyWithWebTab, currentDeviceId, viewerIsOwner = true, tab = true)

        // Check
        val revocable = actual.flatMap { it.devices }.filter { it.canRevoke }.map { it.id }
        assertEquals(emptyList(), revocable)
    }

    @Test
    fun `WHEN a web tab leaves with unsent changes EXPECT the warning about losing them`() {
        // Prepare
        val pending = 3L

        // Do
        val actual = leaveDialogTexts(tab = true, pending = pending)

        // Check
        val expected = LeaveDialogTexts(
            title = "Выйти из веб-версии?",
            text = "Чтобы вернуться, понадобится новый код с телефона. Неотправленные изменения пропадут.",
            confirm = "Выйти",
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a web tab leaves with everything sent EXPECT no warning about unsent changes`() {
        // Prepare
        val pending = 0L

        // Do
        val actual = leaveDialogTexts(tab = true, pending = pending)

        // Check
        val expected = "Чтобы вернуться, понадобится новый код с телефона."
        assertEquals(expected, actual.text)
    }

    @Test
    fun `WHEN an app leaves the family EXPECT the family leave dialog`() {
        // Prepare
        val pending = 3L

        // Do
        val actual = leaveDialogTexts(tab = false, pending = pending)

        // Check
        val expected = LeaveDialogTexts(
            title = "Выйти из семьи?",
            text = "Синхронизация остановится. Данные останутся на этом устройстве, но изменения больше не будут " +
                "отправляться. Вернуться можно только по новому коду — с заменой данных.",
            confirm = "Выйти",
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync has a problem and rejected records EXPECT both texts`() {
        // Prepare
        val status = connected(Role.OWNER, problem = SyncProblem.Network("timeout"), rejected = 3)

        // Do
        val screen = screenState(status, family) as SyncScreenState.Connected

        // Check
        val expected = "Нет связи с сервером — повторю позже\nСервер отклонил 3 изменения"
        assertEquals(expected, screen.problem)
    }

    @Test
    fun `WHEN sync is running after a network problem with rejected records EXPECT only rejected text`() {
        // Prepare
        val status = connected(Role.OWNER, problem = SyncProblem.Network("timeout"), rejected = 2).copy(running = true)

        // Do
        val screen = screenState(status, family) as SyncScreenState.Connected

        // Check
        val expected = "Сервер отклонил 2 изменения"
        val actual = screen.problem
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN wrong bootstrap secret on create EXPECT secret message`() {
        // Prepare
        val error = SyncApiException(403, ApiErrors.FORBIDDEN)

        // Do
        val actual = syncErrorText(error, SyncAction.Create)

        // Check
        assertEquals("Неверный секрет сервера", actual)
    }

    @Test
    fun `WHEN invite code is invalid EXPECT code message`() {
        // Prepare
        val error = SyncApiException(400, ApiErrors.INVITE_INVALID)

        // Do
        val actual = syncErrorText(error, SyncAction.Join)

        // Check
        assertEquals("Код недействителен или истёк", actual)
    }

    @Test
    fun `WHEN last owner device on revoke and on leave EXPECT different messages`() {
        // Prepare
        val error = SyncApiException(409, ApiErrors.LAST_OWNER_DEVICE)

        // Do
        val actual = listOf(syncErrorText(error, SyncAction.Revoke), syncErrorText(error, SyncAction.Leave))

        // Check
        val expected = listOf(
            "Нельзя отозвать последнее устройство владельца",
            "Это последнее устройство владельца — выйти из семьи нельзя",
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN network fails EXPECT no connection message`() {
        // Prepare
        val error = SyncNetworkException(IOException("refused"))

        // Do
        val actual = syncErrorText(error, SyncAction.Join)

        // Check
        assertEquals(NO_CONNECTION, actual)
    }

    @Test
    fun `WHEN synced 5 minutes ago with pending changes EXPECT relative time and queue`() {
        // Prepare
        val lastSyncAt = now.toEpochMilliseconds() - 5 * 60_000

        // Do
        val actual = statusLine(running = false, lastSyncAt = lastSyncAt, pending = 2, now = now, timeZone = zone)

        // Check
        assertEquals("Синхронизировано 5 мин назад · в очереди 2 изменения", actual)
    }

    @Test
    fun `WHEN synced yesterday EXPECT day and local time`() {
        // Prepare
        val lastSyncAt = Instant.parse("2026-12-01T17:05:00Z").toEpochMilliseconds()

        // Do
        val actual = momentText(lastSyncAt, now, zone)

        // Check
        assertEquals("вчера в 21:05", actual)
    }

    @Test
    fun `WHEN invite code shown and typed back EXPECT dashed form and clean code`() {
        // Prepare
        val code = "ABCD2345"

        // Do
        val actual = formatInviteCode(code) to normalizeInviteCode(" abcd-2345 ")

        // Check
        assertEquals("ABCD-2345" to "ABCD2345", actual)
    }

    @Test
    fun `WHEN server url shown EXPECT host without scheme and slash`() {
        // Prepare / Do
        val actual = serverHost("https://sync.example.invalid/")

        // Check
        assertEquals("sync.example.invalid", actual)
    }

    @Test
    fun `WHEN invite expires tomorrow EXPECT text without trailing sentence`() {
        // Prepare
        val expiresAt = Instant.parse("2026-12-03T10:05:00Z").toEpochMilliseconds()

        // Do
        val actual = inviteExpiryText(expiresAt, now, zone)

        // Check
        assertEquals("Действует до завтра, 14:05", actual)
    }

    @Test
    fun `WHEN invite shared EXPECT link and code with expiry`() {
        // Prepare
        val expiresAt = Instant.parse("2026-12-03T10:05:00Z").toEpochMilliseconds()
        val expected = "Приглашение в семью moneta. Откройте ссылку на телефоне: moneta://join?code=K7QM2XPA  " +
            "Или введите код вручную: K7QM-2XPA. Действует до завтра, 14:05."

        // Do
        val actual = inviteShareText("K7QM2XPA", "moneta://join?code=K7QM2XPA", expiresAt, now, zone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN not connected EXPECT no settings line`() {
        // Prepare / Do
        val actual = settingsLine(SyncStatus.NotConnected, now, zone)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN device revoked or app outdated EXPECT error lines`() {
        // Prepare
        val expected = listOf(
            SyncSummaryLine("Устройство отключено от семьи", "link_off", RowTone.Error),
            SyncSummaryLine("Обновите приложение", "system_update", RowTone.Error),
        )

        // Do
        val actual = listOf(settingsLine(SyncStatus.Revoked, now, zone), settingsLine(SyncStatus.Outdated, now, zone))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN synced 5 minutes ago EXPECT cloud done with family name and time`() {
        // Prepare
        val status = connected(Role.OWNER).copy(lastSyncAt = now.toEpochMilliseconds() - 5 * 60_000)
        val expected = SyncSummaryLine("Леоновы · 5 мин назад", "cloud_done", RowTone.Normal)

        // Do
        val actual = settingsLine(status, now, zone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync is running EXPECT sync line`() {
        // Prepare
        val status = connected(Role.OWNER).copy(running = true)
        val expected = SyncSummaryLine("Леоновы · синхронизирую…", "sync", RowTone.Normal)

        // Do
        val actual = settingsLine(status, now, zone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN changes wait in queue without problems EXPECT upload line`() {
        // Prepare
        val status = connected(Role.OWNER).copy(pending = 3)
        val expected = SyncSummaryLine("Леоновы · в очереди 3", "cloud_upload", RowTone.Normal)

        // Do
        val actual = settingsLine(status, now, zone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN network problem EXPECT error line even with a queue`() {
        // Prepare
        val status = connected(Role.OWNER, problem = SyncProblem.Network(null)).copy(pending = 3)
        val expected = SyncSummaryLine("Нет связи с сервером — повторю позже", "cloud_off", RowTone.Error)

        // Do
        val actual = settingsLine(status, now, zone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync is running with a network problem EXPECT sync line`() {
        // Prepare
        val status = connected(Role.OWNER, problem = SyncProblem.Network(null)).copy(running = true)
        val expected = SyncSummaryLine("Леоновы · синхронизирую…", "sync", RowTone.Normal)

        // Do
        val actual = settingsLine(status, now, zone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN never synced and family unnamed EXPECT capitalised text without name`() {
        // Prepare
        val status = connected(Role.OWNER).copy(familyName = null)
        val expected = SyncSummaryLine("Ещё не синхронизировалось", "cloud_done", RowTone.Normal)

        // Do
        val actual = settingsLine(status, now, zone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family is on our sync subdomain EXPECT an https link to the site`() {
        // Prepare
        val expected = "https://example.invalid/join?c=K7QM2XPA"

        // Do
        val actual = inviteLink("https://sync.example.invalid", "K7QM2XPA", "https://sync.example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family is on another server EXPECT a moneta link with the server`() {
        // Prepare
        val expected = "moneta://join?server=https://sync.other.invalid&code=K7QM2XPA"

        // Do
        val actual = inviteLink("https://sync.other.invalid", "K7QM2XPA", "https://sync.example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN our server is not set EXPECT a moneta link with the server`() {
        // Prepare
        val expected = "moneta://join?server=http://10.0.2.2:8080&code=K7QM2XPA"

        // Do
        val actual = inviteLink("http://10.0.2.2:8080", "K7QM2XPA", null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the family is on a plain http address EXPECT a moneta link with the server`() {
        // Prepare
        val expected = "moneta://join?server=http://sync.example.invalid&code=K7QM2XPA"

        // Do
        val actual = inviteLink("http://sync.example.invalid", "K7QM2XPA", "https://sync.example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an invite is made for a family on our server EXPECT an https link in the invite`() {
        // Prepare
        val expected = InviteUi("K7QM2XPA", 1_000L, "https://example.invalid/join?c=K7QM2XPA")

        // Do
        val actual = inviteUi("K7QM2XPA", 1_000L, "https://sync.example.invalid", "https://sync.example.invalid")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN join link opened on a device outside a family EXPECT join form with prefill and servers loaded`() = runBlocking {
        // Prepare
        val link = JoinLink("https://own.example.invalid", "ABCD2345")
        val state = MutableStateFlow(SyncUiState())
        var loaded = 0
        val expected = listOf<Any?>(SyncForm.Join, link, 1)

        // Do
        applyJoinLink(link, inFamily = false, state) { loaded++ }
        val actual = listOf(state.value.form, state.value.joinPrefill, loaded)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN join link opened on a device in a family EXPECT state untouched`() = runBlocking {
        // Prepare
        val state = MutableStateFlow(SyncUiState())
        var loaded = 0
        val expected = listOf<Any?>(SyncUiState(), 0)

        // Do
        applyJoinLink(JoinLink(null, "ABCD2345"), inFamily = true, state) { loaded++ }
        val actual = listOf(state.value, loaded)

        // Check
        assertEquals(expected, actual)
    }
}
