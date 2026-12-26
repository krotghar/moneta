package app.moneta.feature.sync

import app.moneta.core.model.common.httpsJoinLink
import app.moneta.core.model.common.siteAddress
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.sync.client.api.SyncApiException
import app.moneta.sync.client.api.SyncNetworkException
import app.moneta.core.model.common.RowTone
import app.moneta.core.model.common.SyncButtonKind
import app.moneta.core.model.common.SyncButtonState
import app.moneta.core.model.common.SyncNowResult
import app.moneta.core.model.common.SyncSummaryLine
import app.moneta.sync.client.engine.SyncProblem
import app.moneta.sync.client.engine.SyncResult
import app.moneta.sync.client.engine.SyncStatus
import app.moneta.sync.protocol.api.ApiErrors
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** What the user was doing when an error came: the same server answer means different things. */
internal enum class SyncAction { Create, Join, Sync, Invite, Revoke, Leave, Refresh }

internal data class LeaveDialogTexts(val title: String, val text: String, val confirm: String)

internal fun leaveDialogTexts(tab: Boolean, pending: Long, assistants: List<String> = emptyList()): LeaveDialogTexts = if (tab) {
    LeaveDialogTexts(
        title = "Выйти из веб-версии?",
        text = "Чтобы вернуться, понадобится новый код с телефона." +
            if (pending > 0) " Неотправленные изменения пропадут." else "",
        confirm = "Выйти",
    )
} else {
    LeaveDialogTexts(
        title = "Выйти из семьи?",
        text = "Синхронизация остановится. Данные останутся на этом устройстве, но изменения больше не будут " +
            "отправляться. Вернуться можно только по новому коду — с заменой данных." +
            when (assistants.size) {
                0 -> ""
                1 -> " ${assistants.single()}, который подключили с этого устройства, тоже отключится."
                else -> " Помощники, которых подключили с этого устройства, тоже отключатся: ${assistantList(assistants)}."
            },
        confirm = "Выйти",
    )
}

internal const val REVOKED_TITLE = "Устройство отключено"
internal const val REVOKED_TEXT = "Владелец семьи отключил это устройство, или оно вышло из семьи. Данные остаются здесь: " +
    "их можно смотреть и сохранить в резервную копию, но изменения больше не отправляются."
internal const val OUTDATED_TITLE = "Обновите приложение"
internal const val OUTDATED_TEXT = "Сервер говорит на другой версии протокола. Синхронизация продолжится после обновления."
internal const val CREATE_FAMILY_TITLE = "Создать семью"
internal const val CREATE_FAMILY_TEXT = "Данные этого устройства станут общими"
internal const val JOIN_FAMILY_TITLE = "Вступить по коду"
internal const val JOIN_FAMILY_TEXT = "Код даст владелец; данные здесь заменятся данными семьи"
internal const val NO_MEMBERS = "Список участников появится после синхронизации"

/** The line of a wide window about the device it is on: a browser tab says when it signed in and may only leave. */
internal data class OwnDeviceLine(val title: String, val subtitle: String?, val invite: Boolean, val leave: String)

internal fun ownDeviceLine(screen: SyncScreenState.Connected, tab: Boolean, now: Instant, timeZone: TimeZone): OwnDeviceLine {
    val own = screen.members.flatMap { it.devices }.firstOrNull { it.isCurrent }
    if (!tab) return OwnDeviceLine("Это устройство", own?.name, invite = screen.isOwner, leave = "Выйти из семьи")
    val signedIn = own?.let {
        val date = Instant.fromEpochMilliseconds(it.createdAt).toLocalDateTime(timeZone).date
        val year = if (date.year == now.toLocalDateTime(timeZone).year) "" else " ${date.year}"
        "Вход выполнен ${RuDates.dayMonth(date)}$year кодом с телефона"
    }
    return OwnDeviceLine("Этот браузер", signedIn ?: "Вход выполнен кодом с телефона", invite = false, leave = "Выйти")
}

/** What the assistants may do, under the members; [count] is their operations of [month]. */
internal fun assistantNote(count: Int, month: YearMonth, tab: Boolean): String {
    val counted = if (count == 0) {
        ""
    } else {
        ": $count ${ruPlural(count, "операция", "операции", "операций")} ${RuDates.inMonth(month, month.year)}"
    }
    val note = "Claude и Gemini видят и меняют данные семьи. Операции, которые они записали, помечены «ai»$counted."
    if (!tab) return note
    return "$note Подключить помощника или отозвать доступ можно только с телефона: " +
        "«Ещё» → «Подключить Claude или Gemini» и «Синхронизация»."
}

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
internal fun deviceSubtitle(device: DeviceUi, now: Instant, timeZone: TimeZone): String {
    val state = when {
        device.revoked -> "отключено"
        device.isCurrent -> "это устройство"
        device.lastSeenAt != null -> "был в сети ${momentText(device.lastSeenAt, now, timeZone)}"
        else -> "ещё не подключалось"
    }
    return when {
        device.isWeb -> "веб-версия · $state"
        device.isAi -> "ассистент · $state"
        else -> state
    }
}

internal fun revokeText(device: DeviceUi): String = deviceRevokeText(device) + when (device.assistants.size) {
    0 -> ""
    1 -> " Вместе с ним отключится ${device.assistants.single()}, который подключили с этого устройства."
    else -> " Вместе с ним отключатся помощники, которых подключили с этого устройства: ${assistantList(device.assistants)}."
}

/** «Claude, Gemini»; одинаковые — с числом: «Claude (2), Gemini». */
private fun assistantList(names: List<String>): String =
    names.groupingBy { it }.eachCount().entries.joinToString { (name, count) -> if (count == 1) name else "$name ($count)" }

private fun deviceRevokeText(device: DeviceUi): String = when {
    device.isWeb -> "Вкладка выйдет из семьи: чтобы вернуться, в браузере придётся снова войти по коду с телефона."
    device.isAi -> "${device.name} сразу потеряет доступ к данным семьи. Чтобы вернуть его, подключите заново."
    else -> "Устройство перестанет получать и отправлять изменения семьи. Данные на нём останутся."
}

/** «ABCD-EFGH» for an 8-character code; other lengths as they are. */
internal fun formatInviteCode(code: String): String =
    if (code.length == 8) "${code.take(4)}-${code.drop(4)}" else code

/** What a member types: without the dash and spaces, upper case. */
internal fun normalizeInviteCode(input: String): String =
    input.filter { it.isLetterOrDigit() }.uppercase()

/**
 * The link a member opens on the phone. A family on our server ([ourServer], on `sync.<domain>`) gets an https link to
 * the site, which messengers recognise and App Links open; any other family gets `moneta://join` with its [server].
 */
internal fun inviteLink(server: String, code: String, ourServer: String?): String {
    val site = siteAddress(server)
    return if (site != null && site == ourServer?.let(::siteAddress)) {
        httpsJoinLink(site, code)
    } else {
        "moneta://join?server=$server&code=$code"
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
            status.running -> SyncSummaryLine(familyLine(status.familyName, "синхронизирую…"), "sync", RowTone.Normal)
            problem != null -> SyncSummaryLine(problemText(problem), "cloud_off", RowTone.Error)
            status.pending > 0 -> SyncSummaryLine(familyLine(status.familyName, "в очереди ${status.pending}"), "cloud_upload", RowTone.Normal)
            else -> SyncSummaryLine(
                familyLine(status.familyName, status.lastSyncAt?.let { momentText(it, now, timeZone) } ?: "ещё не синхронизировалось"),
                "cloud_done",
                RowTone.Normal,
            )
        }
    }
}

/** The sync button in the toolbar of the feed; `null` while the device is not in a family (no button). */
internal fun toolbarButton(status: SyncStatus, now: Instant, timeZone: TimeZone): SyncButtonState? = when (status) {
    SyncStatus.NotConnected -> null
    SyncStatus.Revoked -> SyncButtonState(
        SyncButtonKind.Attention, "link_off", null,
        "Устройство отключено от семьи", "Устройство отключено от семьи. Открыть синхронизацию",
    )
    SyncStatus.Outdated -> SyncButtonState(
        SyncButtonKind.Attention, "system_update", null,
        "Обновите приложение", "Обновите приложение. Открыть синхронизацию",
    )
    is SyncStatus.Connected -> {
        val problem = status.problem
        val last = status.lastSyncAt?.let { momentText(it, now, timeZone) }
        when {
            status.running -> SyncButtonState(SyncButtonKind.Running, "sync", null, "Синхронизирую…", "Идёт синхронизация")
            problem != null -> {
                val text = if (problem is SyncProblem.Network) "Нет связи с сервером" else problemText(problem)
                SyncButtonState(
                    SyncButtonKind.Error, "cloud_off", null,
                    if (last == null) "$text · ещё не синхронизировалось" else "$text · последний раз $last",
                    "$text. Повторить",
                )
            }
            status.pending > 0 -> {
                val queue = "В очереди ${status.pending} ${ruPlural(status.pending.toPluralInt(), "изменение", "изменения", "изменений")}"
                SyncButtonState(
                    SyncButtonKind.Pending, "cloud_upload",
                    if (status.pending > MAX_BADGE) "$MAX_BADGE+" else status.pending.toString(),
                    if (last == null) "$queue · ещё не синхронизировалось"
                    else "$queue · синхронизировано $last",
                    "Синхронизировать. $queue",
                )
            }
            else -> {
                val text = if (last == null) "Ещё не синхронизировалось" else "Синхронизировано $last"
                SyncButtonState(SyncButtonKind.Done, "cloud_done", null, text, "Синхронизировать. $text")
            }
        }
    }
}

/** The button of the feed with what the side panel of a wide window adds to it. */
internal fun syncButtonState(status: SyncStatus, now: Instant, timeZone: TimeZone): SyncButtonState? =
    toolbarButton(status, now, timeZone)?.let { button ->
        button.copy(
            panelText = panelText(status, now, timeZone) ?: button.description,
            // The panel turns red by this flag; the button of the phone does not read it.
            offline = status is SyncStatus.Connected && (status.problem != null || status.rejected > 0),
        )
    }

/**
 * What the side panel of a wide window says about the same [status]; `null` outside a family, as the button. Unlike the
 * button, [syncAlert] comes before the retry.
 */
internal fun panelText(status: SyncStatus, now: Instant, timeZone: TimeZone, tab: Boolean = isWebTab): String? = when (status) {
    SyncStatus.NotConnected -> null
    SyncStatus.Revoked -> "Устройство отключено от семьи"
    SyncStatus.Outdated -> "Обновите приложение"
    is SyncStatus.Connected -> {
        val last = status.lastSyncAt
        val alert = syncAlert(status.problem, status.pending, status.rejected, tab)
        when {
            alert != null -> alert
            status.running -> "Синхронизация…"
            status.pending > 0 -> "В очереди: ${status.pending}"
            last != null -> "Сохранено ${savedMoment(last, now, timeZone)}"
            else -> "Ещё не синхронизировалось"
        }
    }
}

/**
 * What must not be missed: a problem or edits the server refused; `null` — neither. It stays while a retry is running.
 * A closed [tab] loses both the unsent and the refused edits, so it asks to stay open.
 */
internal fun syncAlert(problem: SyncProblem?, pending: Long, rejected: Long, tab: Boolean): String? {
    if (problem == null && rejected <= 0) return null
    val queued = pending > 0
    val network = problem is SyncProblem.Network
    return buildList {
        if (problem != null) {
            add(
                when {
                    !network -> problemText(problem)
                    tab && queued -> "Нет связи"
                    else -> "Нет связи с сервером"
                },
            )
        }
        when {
            !queued -> Unit
            tab && problem != null -> add("Не отправлено правок: $pending")
            network || problem == null -> add("В очереди: $pending")
        }
        if (rejected > 0) add("Сервер не принял правок: $rejected")
        if (tab && (queued || rejected > 0)) add("Не закрывайте вкладку")
    }.joinToString(". ")
}

/** The «Синхронизация» line of a wide window; [alert] — it is shown red. */
internal data class SyncLine(val text: String, val alert: Boolean)

/** Says the same as the panel when something is wrong; the error of an action is shown apart and never replaces it. */
internal fun familySyncLine(screen: SyncScreenState.Connected, now: Instant, timeZone: TimeZone): SyncLine =
    screen.alert?.let { SyncLine(it, alert = true) }
        ?: SyncLine(statusLine(screen.running, screen.lastSyncAt, screen.pending, now, timeZone), alert = false)

/** «в 22:04» today, with the day before it otherwise: a line that stays on screen must not say «5 мин назад». */
private fun savedMoment(epochMillis: Long, now: Instant, timeZone: TimeZone): String {
    val local = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(timeZone)
    val today = now.toLocalDateTime(timeZone).date
    val time = "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
    return when (today.toEpochDays() - local.date.toEpochDays()) {
        0L -> "в $time"
        1L -> "вчера в $time"
        else -> "${RuDates.dayMonth(local.date)}${if (local.year == today.year) "" else " ${local.year}"} в $time"
    }
}

private const val MAX_BADGE = 99

private const val SAVED_FOR_LATER = "Нет связи с сервером. Изменения сохранены и уйдут позже"

/** What the snackbar of a failed manual sync says, by the status the cycle left behind. */
internal fun syncFailureText(status: SyncStatus): String = when (status) {
    SyncStatus.Revoked -> "Устройство отключено от семьи"
    SyncStatus.Outdated -> "Обновите приложение"
    is SyncStatus.Connected -> when (val problem = status.problem) {
        null, is SyncProblem.Network -> SAVED_FOR_LATER
        else -> problemText(problem)
    }
    SyncStatus.NotConnected -> SAVED_FOR_LATER
}

/** The outcome of a manual cycle for the button: [status] is read after the cycle. */
internal fun syncNowResult(result: SyncResult, status: SyncStatus): SyncNowResult =
    if (result.ok) SyncNowResult.Synced(result.received) else SyncNowResult.Failed(syncFailureText(status))

private fun familyLine(familyName: String?, rest: String): String =
    if (familyName.isNullOrBlank()) rest.replaceFirstChar { it.uppercase() } else "$familyName · $rest"

private fun Long.toPluralInt(): Int = (this % 100).toInt()
