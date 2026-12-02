package app.moneta.feature.sync

import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.DeviceDto
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.MemberDto
import app.moneta.sync.protocol.api.Role
import kotlinx.datetime.TimeZone
import java.io.IOException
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

class SyncUiMappingTest {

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
}
