package app.moneta.feature.update

import app.moneta.core.model.common.AppUpdateRow
import app.moneta.core.model.common.RowProgress
import app.moneta.core.model.common.RowTone
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val utc = TimeZone.UTC
private val now = Instant.parse("2026-12-03T10:00:00Z")
private val info = UpdateInfo(12, "0.2.1", "https://h.example.invalid/a.apk", "00", emptyList(), 19_293_798L, LocalDate(2026, 12, 3))
private val infoWithoutExtras = info.copy(sizeBytes = null, publishedOn = null)

class UpdateTextsTest {

    @Test
    fun `WHEN megabytes formatted EXPECT one decimal with comma`() {
        // Prepare
        val expected = "18,4"

        // Do
        val actual = formatMegabytes(19_293_798L)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN percent formatted EXPECT whole percent rounded down with no-break space`() {
        // Prepare
        val expected = "42\u00A0%"

        // Do
        val actual = percentText(429, 1000)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN checked today EXPECT today with time`() {
        // Prepare
        val expected = "Проверено сегодня в 09:12"

        // Do
        val actual = checkedAtText(Instant.parse("2026-12-03T09:12:00Z").toEpochMilliseconds(), now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN checked yesterday EXPECT yesterday with time`() {
        // Prepare
        val expected = "Проверено вчера в 09:12"

        // Do
        val actual = checkedAtText(Instant.parse("2026-12-02T09:12:00Z").toEpochMilliseconds(), now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN checked earlier this year EXPECT day and month`() {
        // Prepare
        val expected = "Проверено 28 ноября в 09:12"

        // Do
        val actual = checkedAtText(Instant.parse("2026-11-28T09:12:00Z").toEpochMilliseconds(), now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN checked in another year EXPECT year in text`() {
        // Prepare
        val expected = "Проверено 28 ноября 2025 в 09:12"

        // Do
        val actual = checkedAtText(Instant.parse("2025-11-28T09:12:00Z").toEpochMilliseconds(), now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN never checked EXPECT not checked yet`() {
        // Prepare
        val expected = "Ещё не проверялось"

        // Do
        val actual = checkedAtText(null, now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN idle EXPECT checked-at subtitle and check action`() {
        // Prepare
        val expected = AppUpdateRow("Версия 0.2.0", "Ещё не проверялось", null, RowTone.Normal, "Проверить", false, null, false, true)

        // Do
        val actual = updateRow(UpdateState.Idle, null, "0.2.0", now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN checking EXPECT busy row that is not clickable`() {
        // Prepare
        val expected = AppUpdateRow("Версия 0.2.0", "Проверяем обновления…", null, RowTone.Normal, null, true, null, false, false)

        // Do
        val actual = updateRow(UpdateState.Checking, null, "0.2.0", now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN up to date EXPECT latest version row`() {
        // Prepare
        val expected = AppUpdateRow("Версия 0.2.0", "Это последняя версия", "check_circle", RowTone.Normal, "Проверить", false, null, false, true)

        // Do
        val actual = updateRow(UpdateState.UpToDate, null, "0.2.0", now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN check failed EXPECT error row with retry`() {
        // Prepare
        val expected = AppUpdateRow("Версия 0.2.0", "Сервер обновлений недоступен", "error", RowTone.Error, "Повторить", false, null, false, true)

        // Do
        val actual = updateRow(UpdateState.CheckFailed(UpdateFailure.Network), null, "0.2.0", now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN version available EXPECT primary row with badge`() {
        // Prepare
        val expected = AppUpdateRow("Версия 0.2.0", "Доступна версия 0.2.1", "new_releases", RowTone.Primary, "Подробнее", false, null, true, true)

        // Do
        val actual = updateRow(UpdateState.Available(info, true), null, "0.2.0", now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN downloading with total EXPECT progress text and determinate bar`() {
        // Prepare
        val expected = AppUpdateRow(
            "Версия 0.2.0", "Скачиваем 0.2.1 · 9,2 из 18,4 МБ", null, RowTone.Normal, null, false, RowProgress.Determinate(0.5f), true, true,
        )

        // Do
        val actual = updateRow(UpdateState.Downloading(info, 9_646_899L, 19_293_798L), null, "0.2.0", now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN downloading without total EXPECT indeterminate bar and size only`() {
        // Prepare
        val expected = AppUpdateRow(
            "Версия 0.2.0", "Скачиваем 0.2.1 · 7,7 МБ", null, RowTone.Normal, null, false, RowProgress.Indeterminate, true, true,
        )

        // Do
        val actual = updateRow(UpdateState.Downloading(infoWithoutExtras, 8_072_192L, null), null, "0.2.0", now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN no version name EXPECT no row`() {
        // Prepare
        val expected: AppUpdateRow? = null

        // Do
        val actual = updateRow(UpdateState.Idle, null, null, now, utc)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN states mapped to sheet pages EXPECT page per state`() {
        // Prepare
        val expected = listOf(
            UpdateSheetPage.Available,
            UpdateSheetPage.Available,
            UpdateSheetPage.Downloading,
            UpdateSheetPage.HashMismatch,
            UpdateSheetPage.DownloadError,
            UpdateSheetPage.Permission,
            null,
        )

        // Do
        val actual = listOf(
            sheetPage(UpdateState.Available(info, false)),
            sheetPage(UpdateState.ReadyToInstall(info, "p", false)),
            sheetPage(UpdateState.Downloading(info, 1, 2)),
            sheetPage(UpdateState.DownloadFailed(info, UpdateFailure.HashMismatch)),
            sheetPage(UpdateState.DownloadFailed(info, UpdateFailure.Network)),
            sheetPage(UpdateState.ReadyToInstall(info, "p", true)),
            sheetPage(UpdateState.Idle),
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN size and date known EXPECT full sheet subtitle`() {
        // Prepare
        val expected = "Сейчас 0.2.0 · 18,4 МБ · от 3 декабря"

        // Do
        val actual = sheetSubtitle("0.2.0", info, LocalDate(2026, 12, 4))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN size and date unknown EXPECT only current version in subtitle`() {
        // Prepare
        val expected = "Сейчас 0.2.0"

        // Do
        val actual = sheetSubtitle("0.2.0", infoWithoutExtras, LocalDate(2026, 12, 4))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN published in another year EXPECT year in subtitle`() {
        // Prepare
        val expected = "Сейчас 0.2.0 · 18,4 МБ · от 3 декабря 2025"

        // Do
        val actual = sheetSubtitle("0.2.0", info.copy(publishedOn = LocalDate(2025, 12, 3)), LocalDate(2026, 12, 4))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked with a found version EXPECT update page`() {
        // Prepare
        val expected = ForcedPage.Update

        // Do
        val actual = forcedPage(UpdateState.Available(info, auto = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked and the file waits for the permission EXPECT permission page`() {
        // Prepare
        val expected = ForcedPage.Permission

        // Do
        val actual = forcedPage(UpdateState.ReadyToInstall(info, "cache/a.apk", needsPermission = true))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked and the installer was dismissed EXPECT update page again`() {
        // Prepare
        val expected = ForcedPage.Update

        // Do
        val actual = forcedPage(UpdateState.ReadyToInstall(info, "cache/a.apk", needsPermission = false))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked and the file hash differs EXPECT hash mismatch page`() {
        // Prepare
        val expected = ForcedPage.HashMismatch

        // Do
        val actual = forcedPage(UpdateState.DownloadFailed(info, UpdateFailure.HashMismatch))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocked without a found version EXPECT checking page`() {
        // Prepare
        val expected = ForcedPage.Checking

        // Do
        val actual = forcedPage(UpdateState.Idle)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocking text built EXPECT installed version named`() {
        // Prepare
        val expected = "Версия 0.2.0 больше не работает с сервером семьи. Обновите приложение, чтобы продолжить — данные на телефоне сохранятся."

        // Do
        val actual = forcedText("0.2.0")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocking meta built EXPECT new version, size and date`() {
        // Prepare
        val expected = "Новая версия 0.2.1 · 18,4 МБ · от 3 декабря"

        // Do
        val actual = forcedMeta(info, LocalDate(2026, 12, 3))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN blocking meta built without size and date EXPECT only new version`() {
        // Prepare
        val expected = "Новая версия 0.2.1"

        // Do
        val actual = forcedMeta(infoWithoutExtras, LocalDate(2026, 12, 3))

        // Check
        assertEquals(expected, actual)
    }
}
