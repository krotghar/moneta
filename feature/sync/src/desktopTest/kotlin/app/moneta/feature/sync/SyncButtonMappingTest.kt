package app.moneta.feature.sync

import app.moneta.core.model.common.SyncButtonKind
import app.moneta.core.model.common.SyncButtonState
import app.moneta.core.model.common.SyncNowResult
import app.moneta.sync.client.engine.SyncResult
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.Role
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val buttonZone = TimeZone.of("Asia/Yerevan")
private val buttonNow = Instant.parse("2026-12-02T10:00:00Z")
private val fiveMinutesAgo = buttonNow.toEpochMilliseconds() - 5 * 60_000

private val idle = SyncStatus.Connected(
    familyName = "Семья",
    role = Role.OWNER,
    deviceId = "d1",
    lastSyncAt = fiveMinutesAgo,
    pending = 0,
    running = false,
    problem = null,
    rejected = 0,
)

class SyncButtonMappingTest {

    @Test
    fun `WHEN not connected EXPECT no button`() {
        // Prepare / Do
        val actual = toolbarButton(SyncStatus.NotConnected, buttonNow, buttonZone)

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN device revoked EXPECT attention with link off`() {
        // Prepare
        val expected = SyncButtonState(
            SyncButtonKind.Attention, "link_off", null,
            "Устройство отключено от семьи", "Устройство отключено от семьи. Открыть синхронизацию",
        )

        // Do
        val actual = toolbarButton(SyncStatus.Revoked, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN app outdated EXPECT attention with system update`() {
        // Prepare
        val expected = SyncButtonState(
            SyncButtonKind.Attention, "system_update", null,
            "Обновите приложение", "Обновите приложение. Открыть синхронизацию",
        )

        // Do
        val actual = toolbarButton(SyncStatus.Outdated, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync running with a problem EXPECT running before error`() {
        // Prepare
        val status = idle.copy(running = true, problem = SyncProblem.Network("timeout"))
        val expected = SyncButtonState(SyncButtonKind.Running, "sync", null, "Синхронизирую…", "Идёт синхронизация")

        // Do
        val actual = toolbarButton(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN network problem EXPECT error with canvas texts`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"))
        val expected = SyncButtonState(
            SyncButtonKind.Error, "cloud_off", null,
            "Нет связи с сервером · последний раз 5 мин назад", "Нет связи с сервером. Повторить",
        )

        // Do
        val actual = toolbarButton(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server problem EXPECT error with problem text`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Server(500, null))
        val expected = SyncButtonState(
            SyncButtonKind.Error, "cloud_off", null,
            "Ошибка сервера (500) · последний раз 5 мин назад", "Ошибка сервера (500). Повторить",
        )

        // Do
        val actual = toolbarButton(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN skipped records remain EXPECT error with problem text`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Skipped(2, "ACCOUNT a: broken"))
        val expected = SyncButtonState(
            SyncButtonKind.Error, "cloud_off", null,
            "Не удалось применить 2 записи с сервера · последний раз 5 мин назад",
            "Не удалось применить 2 записи с сервера. Повторить",
        )

        // Do
        val actual = toolbarButton(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN two changes wait EXPECT pending with badge and plural`() {
        // Prepare
        val status = idle.copy(pending = 2)
        val expected = SyncButtonState(
            SyncButtonKind.Pending, "cloud_upload", "2",
            "В очереди 2 изменения · синхронизировано 5 мин назад", "Синхронизировать. В очереди 2 изменения",
        )

        // Do
        val actual = toolbarButton(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 150 changes wait EXPECT badge 99 plus`() {
        // Prepare
        val status = idle.copy(pending = 150)
        val expected = "99+"

        // Do
        val actual = toolbarButton(status, buttonNow, buttonZone)?.badge

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN synced 5 minutes ago EXPECT done with time`() {
        // Prepare
        val expected = SyncButtonState(
            SyncButtonKind.Done, "cloud_done", null,
            "Синхронизировано 5 мин назад", "Синхронизировать. Синхронизировано 5 мин назад",
        )

        // Do
        val actual = toolbarButton(idle, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN never synced EXPECT done without time`() {
        // Prepare
        val status = idle.copy(lastSyncAt = null)
        val expected = SyncButtonState(
            SyncButtonKind.Done, "cloud_done", null,
            "Ещё не синхронизировалось", "Синхронизировать. Ещё не синхронизировалось",
        )

        // Do
        val actual = toolbarButton(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync failed on network problem EXPECT canvas text`() {
        // Prepare
        val expected = SyncNowResult.Failed("Нет связи с сервером. Изменения сохранены и уйдут позже")

        // Do
        val actual = syncNowResult(SyncResult(ok = false, received = 0), idle.copy(problem = SyncProblem.Network("timeout")))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync failed on server problem EXPECT problem text`() {
        // Prepare
        val expected = SyncNowResult.Failed("Ошибка сервера (500)")

        // Do
        val actual = syncNowResult(SyncResult(ok = false, received = 0), idle.copy(problem = SyncProblem.Server(500, null)))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync failed because device revoked or outdated EXPECT their texts`() {
        // Prepare
        val expected = listOf(
            SyncNowResult.Failed("Устройство отключено от семьи"),
            SyncNowResult.Failed("Обновите приложение"),
        )
        val failed = SyncResult(ok = false, received = 0)

        // Do
        val actual = listOf(syncNowResult(failed, SyncStatus.Revoked), syncNowResult(failed, SyncStatus.Outdated))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN sync succeeded with 3 records EXPECT synced with count`() {
        // Prepare
        val expected = SyncNowResult.Synced(3)

        // Do
        val actual = syncNowResult(SyncResult(ok = true, received = 3), idle)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing waits EXPECT the panel says when it was saved`() {
        // Prepare
        val status = idle
        val expected = "Сохранено в 13:55"

        // Do
        val actual = panelText(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved the day before EXPECT the day named in the panel`() {
        // Prepare
        val status = idle.copy(lastSyncAt = buttonNow.toEpochMilliseconds() - 24 * 60 * 60_000L)
        val expected = "Сохранено вчера в 14:00"

        // Do
        val actual = panelText(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN syncing EXPECT the panel says so`() {
        // Prepare
        val status = idle.copy(running = true)
        val expected = "Синхронизация…"

        // Do
        val actual = panelText(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no network EXPECT the panel says so`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network(null))
        val expected = "Нет связи с сервером"

        // Do
        val actual = panelText(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN changes wait EXPECT the panel counts them`() {
        // Prepare
        val status = idle.copy(pending = 3)
        val expected = "В очереди: 3"

        // Do
        val actual = panelText(status, buttonNow, buttonZone)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no network and a tab holds edits EXPECT the panel counts them through a retry`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"), pending = 3)
        val expected = listOf(
            "Нет связи. Не отправлено правок: 3. Не закрывайте вкладку",
            "Нет связи. Не отправлено правок: 3. Не закрывайте вкладку",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no network and a tab holds no edits EXPECT only the connection line through a retry`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"), pending = 0)
        val expected = listOf(
            "Нет связи с сервером",
            "Нет связи с сервером",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no network and an app holds edits EXPECT the queue named through a retry`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"), pending = 3)
        val expected = listOf(
            "Нет связи с сервером. В очереди: 3",
            "Нет связи с сервером. В очереди: 3",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there is no network and an app holds no edits EXPECT only the connection line through a retry`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"), pending = 0)
        val expected = listOf(
            "Нет связи с сервером",
            "Нет связи с сервером",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server fails and a tab holds edits EXPECT the problem and the count through a retry`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Server(500, null), pending = 3)
        val expected = listOf(
            "Ошибка сервера (500). Не отправлено правок: 3. Не закрывайте вкладку",
            "Ошибка сервера (500). Не отправлено правок: 3. Не закрывайте вкладку",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server fails and a tab holds no edits EXPECT only the problem through a retry`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Server(500, null), pending = 0)
        val expected = listOf(
            "Ошибка сервера (500)",
            "Ошибка сервера (500)",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server fails and an app holds edits EXPECT only the problem through a retry`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Server(500, null), pending = 3)
        val expected = listOf(
            "Ошибка сервера (500)",
            "Ошибка сервера (500)",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the server fails and an app holds no edits EXPECT only the problem through a retry`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Server(500, null), pending = 0)
        val expected = listOf(
            "Ошибка сервера (500)",
            "Ошибка сервера (500)",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN changes wait in a tab without a problem EXPECT the usual queue and sync lines`() {
        // Prepare
        val status = idle.copy(pending = 3)
        val expected = listOf("В очереди: 3", "Синхронизация…")

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a problem stays through a retry EXPECT the button marked offline`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"), pending = 3)
        val expected = listOf(SyncButtonKind.Error to true, SyncButtonKind.Running to true)

        // Do
        val actual = listOf(false, true).map { running ->
            syncButtonState(status.copy(running = running), buttonNow, buttonZone)?.let { it.kind to it.offline }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN changes wait without a problem EXPECT the button not marked offline`() {
        // Prepare
        val status = idle.copy(pending = 3)
        val expected = listOf(SyncButtonKind.Pending to false, SyncButtonKind.Running to false)

        // Do
        val actual = listOf(false, true).map { running ->
            syncButtonState(status.copy(running = running), buttonNow, buttonZone)?.let { it.kind to it.offline }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN records are skipped while the connection works EXPECT the panel to name that, never a lost connection`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Skipped(2, "ACCOUNT a: broken"))
        val problem = "Не удалось применить 2 записи с сервера"
        val expected = listOf("$problem. Не отправлено правок: 3. Не закрывайте вкладку", problem, problem, problem)

        // Do
        val actual = listOf(true to 3L, true to 0L, false to 3L, false to 0L).map { (tab, pending) ->
            panelText(status.copy(pending = pending), buttonNow, buttonZone, tab)
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused and a tab has no queue EXPECT them named and the tab kept`() {
        // Prepare
        val status = idle.copy(problem = null, pending = 0, rejected = 2)
        val expected = listOf(
            "Сервер не принял правок: 2. Не закрывайте вкладку",
            "Сервер не принял правок: 2. Не закрывайте вкладку",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused and a tab has a queue EXPECT both counts`() {
        // Prepare
        val status = idle.copy(problem = null, pending = 3, rejected = 2)
        val expected = listOf(
            "В очереди: 3. Сервер не принял правок: 2. Не закрывайте вкладку",
            "В очереди: 3. Сервер не принял правок: 2. Не закрывайте вкладку",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused and an app has no queue EXPECT them named instead of saved`() {
        // Prepare
        val status = idle.copy(problem = null, pending = 0, rejected = 2)
        val expected = listOf(
            "Сервер не принял правок: 2",
            "Сервер не принял правок: 2",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused and an app has a queue EXPECT both counts`() {
        // Prepare
        val status = idle.copy(problem = null, pending = 3, rejected = 2)
        val expected = listOf(
            "В очереди: 3. Сервер не принял правок: 2",
            "В очереди: 3. Сервер не принял правок: 2",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused without network in a tab with a queue EXPECT all of it`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"), pending = 3, rejected = 2)
        val expected = listOf(
            "Нет связи. Не отправлено правок: 3. Сервер не принял правок: 2. Не закрывайте вкладку",
            "Нет связи. Не отправлено правок: 3. Сервер не принял правок: 2. Не закрывайте вкладку",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused without network in a tab with no queue EXPECT both and the tab kept`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"), pending = 0, rejected = 2)
        val expected = listOf(
            "Нет связи с сервером. Сервер не принял правок: 2. Не закрывайте вкладку",
            "Нет связи с сервером. Сервер не принял правок: 2. Не закрывайте вкладку",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = true) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused without network in an app with a queue EXPECT all of it`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"), pending = 3, rejected = 2)
        val expected = listOf(
            "Нет связи с сервером. В очереди: 3. Сервер не принял правок: 2",
            "Нет связи с сервером. В очереди: 3. Сервер не принял правок: 2",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused without network in an app with no queue EXPECT both`() {
        // Prepare
        val status = idle.copy(problem = SyncProblem.Network("timeout"), pending = 0, rejected = 2)
        val expected = listOf(
            "Нет связи с сервером. Сервер не принял правок: 2",
            "Нет связи с сервером. Сервер не принял правок: 2",
        )

        // Do
        val actual = listOf(false, true).map { panelText(status.copy(running = it), buttonNow, buttonZone, tab = false) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN edits are refused EXPECT the panel red and the button of the phone as before`() {
        // Prepare
        val status = idle.copy(rejected = 2)
        val expected = Triple(true, toolbarButton(idle, buttonNow, buttonZone)?.kind, toolbarButton(idle, buttonNow, buttonZone)?.description)

        // Do
        val button = syncButtonState(status, buttonNow, buttonZone)
        val actual = Triple(button?.offline, button?.kind, button?.description)

        // Check
        assertEquals(expected, actual)
    }
}
