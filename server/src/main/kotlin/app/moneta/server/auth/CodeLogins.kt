package app.moneta.server.auth

import app.moneta.server.millis
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Clock

/**
 * Вход кодом с телефона, как у телевизоров: сайт заводит запрос (id для опроса и короткий код) со своей [T], человек
 * вводит код в приложении на устройстве семьи, сайт опросом забирает вход. Ссылка может только подставить
 * код: подтверждает всегда человек, увидев, кого впускает, иначе он подтвердил бы вход, начатый кем угодно. У каждого сайта свой экземпляр: чужой код не подходит.
 * В памяти.
 */
class CodeLogins<T : Any>(
    private val clock: Clock,
    private val random: SecureRandom = SecureRandom(),
    private val ttlMillis: Long = TTL_MILLIS,
    private val maxPending: Int = MAX_PENDING,
    private val maxPendingPerOwner: Int = MAX_PENDING_PER_OWNER,
) {
    class Start(val id: String, val code: String, val expiresAt: Long)

    class Pending<T>(val payload: T, val expiresAt: Long)

    sealed interface Poll<out T> {
        data object Waiting : Poll<Nothing>

        data class Approved<T>(val approverDeviceId: UUID, val payload: T) : Poll<T>

        data object Unknown : Poll<Nothing>
    }

    private class Request<T>(val id: String, val code: String, val payload: T, val expiresAt: Long, val owner: String?, val number: Long) {
        val approvedBy = AtomicReference<UUID?>()
    }

    private val byId = ConcurrentHashMap<String, Request<T>>()
    private val idByCode = ConcurrentHashMap<String, String>()

    private var lastNumber = 0L

    /**
     * `null` — незавершённых запросов слишком много. У [owner] (сеть, откуда пришёл запрос) их не больше
     * [maxPendingPerOwner]: новый вытесняет его же самый старый неподтверждённый, чтобы один адрес не занял все места.
     * Когда заняты все [maxPending], место уступает тот, у кого неподтверждённых больше всех; подтверждённые не вытесняются.
     */
    @Synchronized
    fun start(payload: T, owner: String? = null): Start? {
        val now = clock.millis()
        byId.values.filter { it.expiresAt <= now }.forEach(::drop)
        if (owner != null) {
            val own = byId.values.filter { it.owner == owner }
            if (own.size >= maxPendingPerOwner) drop(own.filter { it.approvedBy.get() == null }.minByOrNull { it.number } ?: return null)
        }
        if (byId.size >= maxPending) drop(oldestOfLargestOwner()?.takeIf { owner != null } ?: return null)
        var code: String
        do {
            code = String(CharArray(CODE_LENGTH) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })
        } while (idByCode.containsKey(code))
        val id = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(ID_BYTES).also(random::nextBytes))
        val request = Request(id, code, payload, now + ttlMillis, owner, ++lastNumber)
        byId[id] = request
        idByCode[code] = id
        return Start(id, code, request.expiresAt)
    }

    /** Живой запрос по [code], набранному в приложении; `null` — такого нет. */
    fun inspect(code: String): Pending<T>? = live(code)?.let { Pending(it.payload, it.expiresAt) }

    /** То же по [id] страницы, не забирая запрос. */
    fun peek(id: String): T? = byId[id]?.takeIf { it.expiresAt > clock.millis() }?.payload

    /**
     * Подтверждение устройством [deviceId]; `false` — такого живого запроса нет или его уже подтвердило другое
     * устройство: подтвердивший не перезаписывается. Под одним замком с [start]: подтверждаемый запрос не вытеснят.
     */
    @Synchronized
    fun approve(code: String, deviceId: UUID): Boolean {
        val request = live(code) ?: return false
        return request.approvedBy.compareAndSet(null, deviceId) || request.approvedBy.get() == deviceId
    }

    /** Подтверждённый запрос отдаётся один раз и исчезает. */
    fun poll(id: String): Poll<T> {
        val request = byId[id] ?: return Poll.Unknown
        if (request.expiresAt <= clock.millis()) {
            drop(request)
            return Poll.Unknown
        }
        val approver = request.approvedBy.get() ?: return Poll.Waiting
        return if (byId.remove(id, request)) {
            idByCode.remove(request.code, id)
            Poll.Approved(approver, request.payload)
        } else {
            Poll.Unknown
        }
    }

    private fun oldestOfLargestOwner(): Request<T>? =
        byId.values.filter { it.owner != null && it.approvedBy.get() == null }
            .groupBy { it.owner }.values
            .map { own -> own.size to own.minBy { it.number } }
            .maxWithOrNull(compareBy({ (size, _) -> size }, { (_, oldest) -> -oldest.number }))?.second

    private fun live(code: String): Request<T>? {
        val requestId = idByCode[normalizeCode(code)] ?: return null
        return byId[requestId]?.takeIf { it.expiresAt > clock.millis() }
    }

    private fun drop(request: Request<T>) {
        byId.remove(request.id, request)
        idByCode.remove(request.code, request.id)
    }

    companion object {
        const val TTL_MILLIS = 10 * 60_000L
        const val MAX_PENDING = 1_000
        const val MAX_PENDING_PER_OWNER = 30
        const val CODE_LENGTH = 6

        /** Без похожих друг на друга `0 O 1 I L`. */
        const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        private const val ID_BYTES = 24

        fun normalizeCode(input: String): String = input.uppercase().filter { it.isLetterOrDigit() }
    }
}
