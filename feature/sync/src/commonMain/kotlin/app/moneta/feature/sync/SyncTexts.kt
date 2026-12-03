package app.moneta.feature.sync

import app.moneta.core.model.common.httpsJoinLink
import app.moneta.core.model.common.siteAddress
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.core.model.common.RowTone
import app.moneta.core.model.common.SyncSummaryLine
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.ApiErrors
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** What the user was doing when an error came: the same server answer means different things. */
internal enum class SyncAction { Create, Join, Sync, Invite, Revoke, Leave, Refresh }

internal const val NO_CONNECTION = "Нет связи с сервером. Проверьте адрес и интернет"

internal fun syncErrorText(error: Throwable, action: SyncAction): String = when (error) {
    is SyncNetworkException -> NO_CONNECTION
    is SyncApiException -> apiErrorText(error.status, error.error, action)
    else -> "Что-то пошло не так. Попробуйте ещё раз"
}

internal fun apiErrorText(status: Int, error: String?, action: SyncAction): String = when {
    error == ApiErrors.INVITE_INVALID -> "Код недействителен или истёк"
    error == ApiErrors.FORBIDDEN && action == SyncAction.Create -> "Неверный секрет сервера"
    error == ApiErrors.FORBIDDEN -> "Это может сделать только владелец семьи"
    error == ApiErrors.BOOTSTRAP_DISABLED -> "На этом сервере нельзя создать семью"
    error == ApiErrors.LAST_OWNER_DEVICE && action == SyncAction.Leave ->
        "Это последнее устройство владельца — выйти из семьи нельзя"
    error == ApiErrors.LAST_OWNER_DEVICE -> "Нельзя отозвать последнее устройство владельца"
    error == ApiErrors.RATE_LIMITED || status == 429 -> "Слишком много попыток. Попробуйте позже"
    error == ApiErrors.UNSUPPORTED_VERSION || status == 426 -> "Обновите приложение"
    error == ApiErrors.UNAUTHORIZED || error == ApiErrors.DEVICE_REVOKED || status == 401 -> "Устройство отключено от семьи"
    error == ApiErrors.BAD_REQUEST -> "Сервер не принял данные. Проверьте поля"
    error == ApiErrors.NOT_FOUND || status == 404 -> "Сервер не нашёл адрес. Проверьте адрес сервера"
    else -> "Ошибка сервера ($status)"
}

internal fun problemText(problem: SyncProblem): String = when (problem) {
    is SyncProblem.Network -> "Нет связи с сервером — повторю позже"
    is SyncProblem.Server -> apiErrorText(problem.status, problem.error, SyncAction.Sync)
    is SyncProblem.Skipped ->
        "Не удалось применить ${problem.count} ${ruPlural(problem.count, "запись", "записи", "записей")} с сервера"
    is SyncProblem.Failure ->
        if (problem.message.isNullOrBlank()) "Ошибка синхронизации — повторю позже" else "Ошибка синхронизации: ${problem.message}"
}

internal fun rejectedText(rejected: Long): String {
    val n = rejected.toPluralInt()
    return "Сервер отклонил $rejected ${ruPlural(n, "изменение", "изменения", "изменений")}"
}

/** «Синхронизирую…» while running, otherwise when it last succeeded and how much waits in the queue. */
internal fun statusLine(running: Boolean, lastSyncAt: Long?, pending: Long, now: Instant, timeZone: TimeZone): String {
    if (running) return "Синхронизирую…"
    val last = if (lastSyncAt == null) "Ещё не синхронизировалось" else "Синхронизировано ${momentText(lastSyncAt, now, timeZone)}"
    if (pending <= 0) return last
    val n = pending.toPluralInt()
    return "$last · в очереди $pending ${ruPlural(n, "изменение", "изменения", "изменений")}"
}

/** «только что», «5 мин назад», «сегодня в 14:05», «вчера в 14:05», «28 ноября в 14:05». */
internal fun momentText(epochMillis: Long, now: Instant, timeZone: TimeZone): String {
    val moment = Instant.fromEpochMilliseconds(epochMillis)
    val minutes = (now - moment).inWholeMinutes
    if (minutes in 0..0) return "только что"
    if (minutes in 1..59) return "$minutes мин назад"
    val local = moment.toLocalDateTime(timeZone)
    val today = now.toLocalDateTime(timeZone).date
    val time = "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
    val day = when (today.toEpochDays() - local.date.toEpochDays()) {
        0L -> "сегодня"
        1L -> "вчера"
        else -> if (local.year == today.year) RuDates.dayMonth(local.date) else "${RuDates.dayMonth(local.date)} ${local.year}"
    }
    return "$day в $time"
}

/** Second line of a device row. */
internal fun deviceSubtitle(device: DeviceUi, now: Instant, timeZone: TimeZone): String = when {
    device.revoked -> "отключено"
    device.isCurrent -> "это устройство"
    device.lastSeenAt != null -> "был в сети ${momentText(device.lastSeenAt, now, timeZone)}"
    else -> "ещё не подключалось"
}

/** «ABCD-EFGH» for an 8-character code; other lengths as they are. */
internal fun formatInviteCode(code: String): String =
    if (code.length == 8) "${code.take(4)}-${code.drop(4)}" else code

/** What a member types: without the dash and spaces, upper case. */
internal fun normalizeInviteCode(input: String): String =
    input.filter { it.isLetterOrDigit() }.uppercase()

/**
 * The link a member opens on the phone; [server] is `null` when the app has the address built in. With the built-in
 * server on `sync.<domain>` ([builtIn]) — an https link to the site, which messengers recognise and App Links open.
 */
internal fun inviteLink(server: String?, code: String, builtIn: String? = null): String {
    val site = builtIn?.let(::siteAddress)
    return when {
        !server.isNullOrBlank() -> "moneta://join?server=$server&code=$code"
        site != null -> httpsJoinLink(site, code)
        else -> "moneta://join?code=$code"
    }
}

/** `завтра, 14:05`: when an invitation stops working. */
private fun expiryMoment(expiresAt: Long, now: Instant, timeZone: TimeZone): String {
    val local = Instant.fromEpochMilliseconds(expiresAt).toLocalDateTime(timeZone)
    val today = now.toLocalDateTime(timeZone).date
    val time = "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
    val day = when (local.date.toEpochDays() - today.toEpochDays()) {
        0L -> "сегодня"
        1L -> "завтра"
        else -> RuDates.dayMonth(local.date)
    }
    return "$day, $time"
}

/** `Действует до завтра, 14:05` — without a full stop. */
internal fun inviteExpiryText(expiresAt: Long, now: Instant, timeZone: TimeZone): String =
    "Действует до ${expiryMoment(expiresAt, now, timeZone)}"

/** The message the «Поделиться» button sends: the link and the code for typing it by hand. */
internal fun inviteShareText(code: String, link: String, expiresAt: Long, now: Instant, timeZone: TimeZone): String =
    "Приглашение в семью moneta. Откройте ссылку на телефоне: $link  " +
        "Или введите код вручную: ${formatInviteCode(code)}. Действует до ${expiryMoment(expiresAt, now, timeZone)}."

private fun normalizeServer(url: String?): String? = url?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }

/** The server field starts open when there is no built-in address or this device already uses another one. */
internal fun serverFieldExpanded(saved: String?, builtIn: String?): Boolean {
    val savedUrl = normalizeServer(saved)
    val builtInUrl = normalizeServer(builtIn)
    return builtInUrl == null || (savedUrl != null && savedUrl != builtInUrl)
}

/** `sync.example.org`: the address without the scheme and the trailing slash. */
internal fun serverHost(url: String): String =
    url.trim().removePrefix("https://").removePrefix("http://").trimEnd('/')

/** The sync line of the «Ещё» screen; `null` while the device is not in a family. */
internal fun settingsLine(status: SyncStatus, now: Instant, timeZone: TimeZone): SyncSummaryLine? = when (status) {
    SyncStatus.NotConnected -> null
    SyncStatus.Revoked -> SyncSummaryLine("Устройство отключено от семьи", "link_off", RowTone.Error)
    SyncStatus.Outdated -> SyncSummaryLine("Обновите приложение", "system_update", RowTone.Error)
    is SyncStatus.Connected -> {
        val problem = status.problem
        when {
            problem != null -> SyncSummaryLine(problemText(problem), "cloud_off", RowTone.Error)
            status.running -> SyncSummaryLine(familyLine(status.familyName, "синхронизирую…"), "sync", RowTone.Normal)
            status.pending > 0 -> SyncSummaryLine(familyLine(status.familyName, "в очереди ${status.pending}"), "cloud_upload", RowTone.Normal)
            else -> SyncSummaryLine(
                familyLine(status.familyName, status.lastSyncAt?.let { momentText(it, now, timeZone) } ?: "ещё не синхронизировалось"),
                "cloud_done",
                RowTone.Normal,
            )
        }
    }
}

private fun familyLine(familyName: String?, rest: String): String =
    if (familyName.isNullOrBlank()) rest.replaceFirstChar { it.uppercase() } else "$familyName · $rest"

private fun Long.toPluralInt(): Int = (this % 100).toInt()
