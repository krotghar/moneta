package app.moneta.feature.update

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.common.AppUpdateRow
import app.moneta.core.model.common.AppUpdates
import app.moneta.core.model.common.RowProgress
import app.moneta.core.model.common.RowTone
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

private const val BYTES_IN_MEGABYTE = 1_048_576L
private const val NO_BREAK_SPACE = " "

/** `7,7`, `18,4`: megabytes with one decimal and a comma. */
internal fun formatMegabytes(bytes: Long): String {
    val tenths = (bytes * 10 + BYTES_IN_MEGABYTE / 2) / BYTES_IN_MEGABYTE
    return "${tenths / 10},${tenths % 10}"
}

/** `42 %` (a no-break space): whole percents, rounded down. */
internal fun percentText(received: Long, total: Long): String {
    val percent = if (total <= 0) 0 else (received * 100 / total).coerceIn(0, 100)
    return "$percent${NO_BREAK_SPACE}%"
}

private fun clockText(local: kotlinx.datetime.LocalDateTime): String =
    "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"

/** `Проверено сегодня в 09:12`, `… вчера в 09:12`, `… 28 ноября в 09:12`, another year — `… 28 ноября 2025 в 09:12`. */
internal fun checkedAtText(lastCheckAt: Long?, now: Instant, timeZone: TimeZone): String {
    if (lastCheckAt == null) return "Ещё не проверялось"
    val local = Instant.fromEpochMilliseconds(lastCheckAt).toLocalDateTime(timeZone)
    val today = now.toLocalDateTime(timeZone).date
    val day = when (today.toEpochDays() - local.date.toEpochDays()) {
        0L -> "сегодня"
        1L -> "вчера"
        else -> if (local.year == today.year) RuDates.dayMonth(local.date) else "${RuDates.dayMonth(local.date)} ${local.year}"
    }
    return "Проверено $day в ${clockText(local)}"
}

internal fun downloadingText(versionName: String, receivedBytes: Long, totalBytes: Long?): String =
    if (totalBytes == null) {
        "Скачиваем $versionName · ${formatMegabytes(receivedBytes)} МБ"
    } else {
        "Скачиваем $versionName · ${formatMegabytes(receivedBytes)} из ${formatMegabytes(totalBytes)} МБ"
    }

/** The row of the settings screen for [state]; `null` when the app has no version to show (desktop). */
internal fun updateRow(state: UpdateState, lastCheckAt: Long?, versionName: String?, now: Instant, timeZone: TimeZone): AppUpdateRow? {
    versionName ?: return null
    val title = "Версия $versionName"
    return when (state) {
        UpdateState.Idle -> AppUpdateRow(title, checkedAtText(lastCheckAt, now, timeZone), null, RowTone.Normal, "Проверить", false, null, false, true)
        UpdateState.Checking -> AppUpdateRow(title, "Проверяем обновления…", null, RowTone.Normal, null, true, null, false, false)
        UpdateState.UpToDate -> AppUpdateRow(title, "Это последняя версия", "check_circle", RowTone.Normal, "Проверить", false, null, false, true)
        is UpdateState.CheckFailed ->
            AppUpdateRow(title, "Сервер обновлений недоступен", "error", RowTone.Error, "Повторить", false, null, false, true)
        is UpdateState.Available -> availableRow(title, state.info)
        is UpdateState.DownloadFailed -> availableRow(title, state.info)
        is UpdateState.ReadyToInstall -> availableRow(title, state.info)
        is UpdateState.Downloading -> {
            val progress = state.totalBytes?.takeIf { it > 0 }?.let { RowProgress.Determinate((state.receivedBytes.toFloat() / it).coerceIn(0f, 1f)) }
                ?: RowProgress.Indeterminate
            AppUpdateRow(
                title, downloadingText(state.info.versionName, state.receivedBytes, state.totalBytes), null, RowTone.Normal, null, false, progress, true, true,
            )
        }
    }
}

private fun availableRow(title: String, info: UpdateInfo) =
    AppUpdateRow(title, "Доступна версия ${info.versionName}", "new_releases", RowTone.Primary, "Подробнее", false, null, true, true)

internal enum class UpdateSheetPage { Available, Downloading, HashMismatch, DownloadError, Permission }

/** The sheet page for [state]; `null` — nothing to show. */
internal fun sheetPage(state: UpdateState): UpdateSheetPage? = when (state) {
    is UpdateState.Available -> UpdateSheetPage.Available
    is UpdateState.ReadyToInstall -> if (state.needsPermission) UpdateSheetPage.Permission else UpdateSheetPage.Available
    is UpdateState.Downloading -> UpdateSheetPage.Downloading
    is UpdateState.DownloadFailed ->
        if (state.reason == UpdateFailure.HashMismatch) UpdateSheetPage.HashMismatch else UpdateSheetPage.DownloadError
    else -> null
}

/** `Сейчас 0.1.9 · 18,4 МБ · от 3 декабря`: the parts that are unknown are skipped. */
internal fun sheetSubtitle(currentName: String?, info: UpdateInfo, today: LocalDate): String {
    val published = info.publishedOn?.let {
        val day = RuDates.dayMonth(it)
        "от " + if (it.year == today.year) day else "$day ${it.year}"
    }
    return listOfNotNull(
        currentName?.let { "Сейчас $it" },
        info.sizeBytes?.let { "${formatMegabytes(it)} МБ" },
        published,
    ).joinToString(" · ")
}

internal class ControllerAppUpdates(
    private val controller: UpdateController,
    private val platform: UpdatePlatform,
    private val clock: Clock,
    private val timeZone: () -> TimeZone,
) : AppUpdates {
    override fun observeRow(): Flow<AppUpdateRow?> = combine(controller.state, controller.lastCheckAt) { state, lastCheckAt ->
        updateRow(state, lastCheckAt, platform.currentVersionName(), clock.now(), timeZone())
    }

    override fun onRowClick() = controller.onRowClick()
}

internal enum class ForcedPage { Update, Downloading, Permission, HashMismatch, DownloadError, Checking }

/** The page of the blocking screen for [state]; a state without a found version shows the check with «Повторить». */
internal fun forcedPage(state: UpdateState): ForcedPage = when (state) {
    is UpdateState.Available -> ForcedPage.Update
    is UpdateState.ReadyToInstall -> if (state.needsPermission) ForcedPage.Permission else ForcedPage.Update
    is UpdateState.Downloading -> ForcedPage.Downloading
    is UpdateState.DownloadFailed ->
        if (state.reason == UpdateFailure.HashMismatch) ForcedPage.HashMismatch else ForcedPage.DownloadError
    else -> ForcedPage.Checking
}

/** `Версия 0.6.1 больше не работает с сервером семьи. …`; without the installed name — a shorter first sentence. */
internal fun forcedText(currentName: String?): String =
    (if (currentName != null) "Версия $currentName больше не работает с сервером семьи. " else "Эта версия больше не работает с сервером семьи. ") +
        "Обновите приложение, чтобы продолжить — данные на телефоне сохранятся."

/** `Новая версия 0.7.0 · 18,4 МБ · от 20 декабря`. */
internal fun forcedMeta(info: UpdateInfo, today: LocalDate): String =
    listOf("Новая версия ${info.versionName}", sheetSubtitle(null, info, today)).filter { it.isNotEmpty() }.joinToString(" · ")
