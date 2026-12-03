package app.moneta.server.report

import app.moneta.server.millis
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock

/**
 * Вход на сайт отчётов через приложение, как у телевизоров: сайт заводит запрос (id для опроса и короткий код), человек
 * вводит код в приложении на устройстве семьи, сайт опросом забирает вход. Подтверждения по ссылке нет нарочно: им
 * одним нажатием подтверждался бы вход, начатый кем угодно. В памяти.
 */
class ReportLogins(
    private val clock: Clock,
    private val random: SecureRandom = SecureRandom(),
    private val ttlMillis: Long = TTL_MILLIS,
    private val maxPending: Int = MAX_PENDING,
) {
    class Start(val id: String, val code: String, val expiresAt: Long)

    sealed interface Poll {
        data object Pending : Poll

        data class Approved(val deviceId: UUID) : Poll

        data object Unknown : Poll
    }

    private class Request(val id: String, val code: String, val expiresAt: Long) {
        @Volatile
        var approvedBy: UUID? = null
    }

    private val byId = ConcurrentHashMap<String, Request>()
    private val idByCode = ConcurrentHashMap<String, String>()

    /** `null` — незавершённых запросов слишком много. */
    @Synchronized
    fun start(): Start? {
        val now = clock.millis()
        byId.values.filter { it.expiresAt <= now }.forEach(::drop)
        if (byId.size >= maxPending) return null
        var code: String
        do {
            code = String(CharArray(CODE_LENGTH) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })
        } while (idByCode.containsKey(code))
        val id = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(ID_BYTES).also(random::nextBytes))
        val request = Request(id, code, now + ttlMillis)
        byId[id] = request
        idByCode[code] = id
        return Start(id, code, request.expiresAt)
    }

    /** Подтверждение по [code], набранному в приложении; `false` — такого живого запроса нет. */
    fun approve(code: String, deviceId: UUID): Boolean {
        val requestId = idByCode[normalizeCode(code)] ?: return false
        val request = byId[requestId]?.takeIf { it.expiresAt > clock.millis() } ?: return false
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
        val device = request.approvedBy ?: return Poll.Pending
        return if (byId.remove(id, request)) {
            idByCode.remove(request.code, id)
            Poll.Approved(device)
        } else {
            Poll.Unknown
        }
    }

    private fun drop(request: Request) {
        byId.remove(request.id, request)
        idByCode.remove(request.code, request.id)
    }

    companion object {
        const val TTL_MILLIS = 10 * 60_000L
        const val MAX_PENDING = 1_000
        const val CODE_LENGTH = 6

        /** Без похожих друг на друга `0 O 1 I L`. */
        const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        private const val ID_BYTES = 24

        fun normalizeCode(input: String): String = input.uppercase().filter { it.isLetterOrDigit() }
    }
}
