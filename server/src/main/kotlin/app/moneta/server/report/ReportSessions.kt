package app.moneta.server.report

import app.moneta.server.millis
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.time.Clock

/**
 * Вход на сайт отчётов, сохранённый в браузере: `rs_<устройство.срок>.<HMAC>`. Сервер ничего не хранит — подпись
 * ключом из секрета бутстрапа переживает перезапуск; отзыв устройства проверяется по базе при каждом использовании.
 * Без секрета бутстрапа ключ случайный, и вход сбрасывается с перезапуском.
 */
class ReportSessions(
    secret: String,
    private val clock: Clock,
    private val ttlMillis: Long = TTL_MILLIS,
) {
    class Session(val deviceId: UUID, val expiresAt: Long)

    private val key: ByteArray = if (secret.isEmpty()) {
        ByteArray(32).also(SecureRandom()::nextBytes)
    } else {
        MessageDigest.getInstance("SHA-256").digest("moneta-report-session|$secret".toByteArray(Charsets.UTF_8))
    }

    fun issue(deviceId: UUID): String {
        val payload = "$deviceId.${clock.millis() + ttlMillis}"
        return PREFIX + b64(payload.toByteArray(Charsets.UTF_8)) + "." + b64(sign(payload))
    }

    /** Устройство живого входа; `null` — подпись не сходится, вход истёк или строка не похожа на вход. */
    fun verify(token: String): Session? {
        if (!token.startsWith(PREFIX)) return null
        val parts = token.removePrefix(PREFIX).split('.')
        if (parts.size != 2) return null
        val payload = runCatching { String(Base64.getUrlDecoder().decode(parts[0]), Charsets.UTF_8) }.getOrNull() ?: return null
        val signature = runCatching { Base64.getUrlDecoder().decode(parts[1]) }.getOrNull() ?: return null
        if (!MessageDigest.isEqual(signature, sign(payload))) return null
        val deviceId = runCatching { UUID.fromString(payload.substringBefore('.')) }.getOrNull() ?: return null
        val expiresAt = payload.substringAfter('.').toLongOrNull() ?: return null
        return Session(deviceId, expiresAt).takeIf { expiresAt > clock.millis() }
    }

    /** Вход старше суток — выдаём новый, чтобы пользующийся сайтом не выпадал через [ttlMillis]. */
    fun needsRefresh(session: Session): Boolean = session.expiresAt - clock.millis() < ttlMillis - REFRESH_AFTER_MILLIS

    private fun sign(payload: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(payload.toByteArray(Charsets.UTF_8))

    private fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    companion object {
        const val PREFIX = "rs_"
        const val TTL_MILLIS = 90L * 24 * 3_600_000
        const val REFRESH_AFTER_MILLIS = 24L * 3_600_000
    }
}
