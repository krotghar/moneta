package app.moneta.server.report

import app.moneta.server.auth.TokenGenerator
import app.moneta.server.auth.TokenHasher
import app.moneta.server.millis
import app.moneta.sync.protocol.api.ReportLinkResponse
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock

/**
 * Одноразовые ссылки на форму баг-репорта для устройств семьи. Живут в памяти процесса: после перезапуска сервера
 * ссылка недействительна, приложение просто запросит новую.
 */
class ReportLinks(
    private val clock: Clock,
    private val tokens: TokenGenerator,
    private val ttlMillis: Long = TTL_MILLIS,
    private val maxPerDevice: Int = MAX_PER_DEVICE,
    private val maxTotal: Int = MAX_TOTAL,
) {
    class Grant internal constructor(val reporter: String, val deviceId: UUID, val issuedAt: Long, val expiresAt: Long)

    private val grants = ConcurrentHashMap<String, Grant>()

    /** `null` — ссылок слишком много (сервер не держит больше [maxTotal]). */
    @Synchronized
    fun issue(reporter: String, deviceId: UUID): ReportLinkResponse? {
        val now = clock.millis()
        grants.entries.removeIf { it.value.expiresAt <= now }
        // У устройства не больше MAX_PER_DEVICE живых ссылок: лишняя вытесняет самую старую.
        grants.entries.filter { it.value.deviceId == deviceId }
            .sortedBy { it.value.issuedAt }
            .dropLast(maxPerDevice - 1)
            .forEach { grants.remove(it.key) }
        if (grants.size >= maxTotal) return null
        val token = tokens.reportLinkToken()
        val expiresAt = now + ttlMillis
        grants[key(token)] = Grant(reporter, deviceId, now, expiresAt)
        return ReportLinkResponse(token, expiresAt)
    }

    /** Кто отправляет по ссылке; `null` — ссылки нет, она истекла или уже использована. */
    fun reporterOf(token: String): String? {
        val grant = grants[key(token)] ?: return null
        return grant.reporter.takeIf { grant.expiresAt > clock.millis() }
    }

    /** Гасит ссылку; из одновременных запросов с одной ссылкой успешен только один. */
    fun take(token: String): Grant? = grants.remove(key(token))?.takeIf { it.expiresAt > clock.millis() }

    /** Возвращает взятую [take] ссылку, когда отчёт не записался: повтор с ней должен пройти. */
    fun giveBack(token: String, grant: Grant) {
        grants[key(token)] = grant
    }

    private fun key(token: String): String = TokenHasher.hash(token).joinToString("") { "%02x".format(it) }

    companion object {
        const val TTL_MILLIS = 30 * 60_000L
        const val MAX_PER_DEVICE = 5
        const val MAX_TOTAL = 10_000
    }
}
