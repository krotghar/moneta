package app.moneta.server.report

import app.moneta.server.auth.TokenGenerator
import app.moneta.server.auth.TokenHasher
import app.moneta.server.millis
import app.moneta.sync.protocol.api.ReportLinkResponse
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
) {
    private class Grant(val reporter: String, val expiresAt: Long)

    private val grants = ConcurrentHashMap<String, Grant>()

    fun issue(reporter: String): ReportLinkResponse {
        val now = clock.millis()
        grants.entries.removeIf { it.value.expiresAt <= now }
        val token = tokens.reportLinkToken()
        val expiresAt = now + ttlMillis
        grants[key(token)] = Grant(reporter, expiresAt)
        return ReportLinkResponse(token, expiresAt)
    }

    /** Кто отправляет по ссылке; `null` — ссылки нет, она истекла или уже использована. */
    fun reporterOf(token: String): String? {
        val grant = grants[key(token)] ?: return null
        return grant.reporter.takeIf { grant.expiresAt > clock.millis() }
    }

    fun consume(token: String) {
        grants.remove(key(token))
    }

    private fun key(token: String): String = TokenHasher.hash(token).joinToString("") { "%02x".format(it) }

    companion object {
        const val TTL_MILLIS = 30 * 60_000L
    }
}
