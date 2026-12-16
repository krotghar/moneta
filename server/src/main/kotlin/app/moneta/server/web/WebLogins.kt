package app.moneta.server.web

import app.moneta.server.millis
import app.moneta.server.report.ReportLogins
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock

/**
 * Вход в веб-версию кодом с телефона, как [ReportLogins], но свой реестр: код сайта отчётов сюда не подходит. Браузер
 * заводит запрос со своим именем, телефон по коду показывает это имя и подтверждает, браузер опросом забирает вход —
 * устройство семьи с токеном синка. В памяти.
 */
class WebLogins(
    private val clock: Clock,
    private val random: SecureRandom = SecureRandom(),
    private val ttlMillis: Long = ReportLogins.TTL_MILLIS,
    private val maxPending: Int = ReportLogins.MAX_PENDING,
) {
    class Start(val id: String, val code: String, val expiresAt: Long)

    class Pending(val deviceName: String, val expiresAt: Long)

    sealed interface Poll {
        data object Waiting : Poll

        data class Approved(val approverDeviceId: UUID, val deviceName: String) : Poll

        data object Unknown : Poll
    }

    private class Request(val id: String, val code: String, val deviceName: String, val expiresAt: Long) {
        @Volatile
        var approvedBy: UUID? = null
    }

    private val byId = ConcurrentHashMap<String, Request>()
    private val idByCode = ConcurrentHashMap<String, String>()

    /** `null` — незавершённых запросов слишком много. */
    @Synchronized
    fun start(deviceName: String): Start? {
        val now = clock.millis()
        byId.values.filter { it.expiresAt <= now }.forEach(::drop)
        if (byId.size >= maxPending) return null
        var code: String
        do {
            code = String(CharArray(ReportLogins.CODE_LENGTH) { ReportLogins.CODE_ALPHABET[random.nextInt(ReportLogins.CODE_ALPHABET.length)] })
        } while (idByCode.containsKey(code))
        val id = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(ID_BYTES).also(random::nextBytes))
        val request = Request(id, code, deviceName, now + ttlMillis)
        byId[id] = request
        idByCode[code] = id
        return Start(id, code, request.expiresAt)
    }

    /** Живой запрос по [code], набранному на телефоне; `null` — такого нет. */
    fun inspect(code: String): Pending? = live(code)?.let { Pending(it.deviceName, it.expiresAt) }

    /** Подтверждение устройством [deviceId]; `false` — такого живого запроса нет. */
    fun approve(code: String, deviceId: UUID): Boolean {
        val request = live(code) ?: return false
        request.approvedBy = deviceId
        return true
    }

    /** Подтверждённый запрос отдаётся один раз и исчезает. */
    fun poll(id: String): Poll {
        val request = byId[id] ?: return Poll.Unknown
        if (request.expiresAt <= clock.millis()) {
            drop(request)
            return Poll.Unknown
        }
        val approver = request.approvedBy ?: return Poll.Waiting
        return if (byId.remove(id, request)) {
            idByCode.remove(request.code, id)
            Poll.Approved(approver, request.deviceName)
        } else {
            Poll.Unknown
        }
    }

    private fun live(code: String): Request? {
        val requestId = idByCode[ReportLogins.normalizeCode(code)] ?: return null
        return byId[requestId]?.takeIf { it.expiresAt > clock.millis() }
    }

    private fun drop(request: Request) {
        byId.remove(request.id, request)
        idByCode.remove(request.code, request.id)
    }

    companion object {
        private const val ID_BYTES = 24
        const val MAX_DEVICE_NAME = 60
        const val DEFAULT_DEVICE_NAME = "Браузер"

        /** Имя от браузера показывается на телефоне: без управляющих символов, коротко, пустое — «Браузер». */
        fun cleanDeviceName(raw: String): String =
            raw.filterNot { Character.getType(it) == Character.FORMAT.toInt() }
                .map { if (it.isISOControl()) ' ' else it }
                .joinToString("")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(MAX_DEVICE_NAME)
                .trim()
                .ifEmpty { DEFAULT_DEVICE_NAME }
    }
}
