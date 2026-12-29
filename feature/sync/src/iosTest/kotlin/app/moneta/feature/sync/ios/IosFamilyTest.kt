package app.moneta.feature.sync.ios

import app.moneta.feature.sync.InviteUi
import app.moneta.feature.sync.SyncForm
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import kotlin.test.Test
import kotlin.test.assertEquals

private val connected = SyncStatus.Connected(
    familyName = "Семья", role = null, deviceId = "d", lastSyncAt = null, pending = 0, running = false, problem = null, rejected = 0,
)

class IosFamilyTest {
    @Test
    fun `WHEN a host is typed without a scheme EXPECT https and other addresses as typed`() {
        // Prepare
        val typed = listOf(" moneta.example.org ", "https://moneta.example.org", "http://127.0.0.1:8080")
        val expected = listOf("https://moneta.example.org", "https://moneta.example.org", "http://127.0.0.1:8080")

        // Do
        val actual = typed.map(::serverAddress)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the form is filled step by step EXPECT it ready only with the whole code and a name`() {
        // Prepare
        val fields = FamilyFields {}
        val expected = listOf(false, false, false, true)

        // Do
        val actual = listOf<() -> Unit>({ fields.server = "moneta.example.org" }, { fields.name = "Вера" }, { fields.code = "K7QM" }, { fields.code = "k7qm-2xvd" })
            .map { step -> step(); fields.ready(SyncForm.Join) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the sync fails or edits are refused or the device is revoked EXPECT the cloud says it`() {
        // Prepare
        val statuses = listOf(
            connected, SyncStatus.NotConnected, connected.copy(problem = SyncProblem.Network(null)), connected.copy(rejected = 2), SyncStatus.Revoked,
        )
        val expected = listOf(
            null, null, "Нет связи с сервером. Изменения сохранены и уйдут позже", "Сервер отклонил 2 изменения", "Устройство отключено от семьи",
        )

        // Do
        val actual = statuses.map(::problem)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an invitation is shared EXPECT the page of the site beside the server and the link of the app without one`() {
        // Prepare
        val invite = InviteUi("K7QM2XVD", 0, "moneta://join?server=https://sync.example.org&code=K7QM2XVD")
        val servers = listOf("https://sync.example.org", "https://money.example.org", null)
        val expected = listOf("https://example.org/join?c=K7QM2XVD", "moneta://join?server=https://money.example.org&code=K7QM2XVD", invite.link)

        // Do
        val actual = servers.map { sharedLink(invite, it) }

        // Check
        assertEquals(expected, actual)
    }
}
