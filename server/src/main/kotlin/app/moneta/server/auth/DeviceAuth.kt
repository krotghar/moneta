package app.moneta.server.auth

import app.moneta.server.ApiException
import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.millis
import app.moneta.server.ts
import app.moneta.sync.protocol.api.ApiErrors
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.WebCookieToken
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import java.sql.Connection
import java.util.UUID
import kotlin.time.Clock

/** [byCookie] — вход из cookie браузера, а не токен запроса. */
data class DevicePrincipal(
    val deviceId: UUID,
    val memberId: UUID,
    val familyId: UUID,
    val role: Role,
    val kind: String = DeviceKinds.APP,
    val byCookie: Boolean = false,
)

/**
 * Проверка `Authorization: Bearer <token>` по хешу токена; у браузера с cookie входа вместо токена [WebCookieToken].
 * Веб-устройство без cookie, не делавшее запросов [webIdleMillis], отзывается здесь же и в [revokeIdle]: токен такой
 * вкладки пропадал вместе с ней. Браузер с cookie по простою не отзывается.
 */
class DeviceAuth(
    private val db: Db,
    private val clock: Clock,
    private val webIdleMillis: Long = WEB_IDLE_MILLIS,
) {

    suspend fun authenticate(call: ApplicationCall): DevicePrincipal {
        val header = call.request.headers[HttpHeaders.Authorization]
        val token = header?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
        if (token.isNullOrEmpty()) throw ApiException(HttpStatusCode.Unauthorized, ApiErrors.UNAUTHORIZED)
        val cookieDevice = WebCookieToken.deviceIdOf(token) ?: return check(token)
        return authenticateBrowser(call, cookieDevice)
    }

    /**
     * Устройство, чей вход хранит браузер; 401 — cookie нет или вход отозван. [deviceId] — чей вход ждёт вкладка: другой в
     * cookie значит, что в браузере уже вошли заново.
     */
    suspend fun authenticateBrowser(call: ApplicationCall, deviceId: String? = null): DevicePrincipal {
        val token = call.webCookie() ?: throw ApiException(HttpStatusCode.Unauthorized, ApiErrors.UNAUTHORIZED)
        return check(token, deviceId).copy(byCookie = true)
    }

    private suspend fun check(token: String, deviceId: String? = null): DevicePrincipal {
        val hash = TokenHasher.hash(token)
        // Отзыв по простою должен закоммититься, поэтому 401 бросается вне транзакции.
        val principal = db.inTx { c ->
            val row = c.query(
                """select d.id, d.member_id, d.family_id, m.role, d.revoked_at is not null, d.last_seen_at, d.created_at, d.kind, d.remembered
                   from device d join member m on m.id = d.member_id where d.token_hash = ?""",
                hash,
            ) { rs ->
                Row(
                    DevicePrincipal(
                        rs.getObject(1, UUID::class.java),
                        rs.getObject(2, UUID::class.java),
                        rs.getObject(3, UUID::class.java),
                        Role.valueOf(rs.getString(4)),
                        rs.getString(8),
                    ),
                    rs.getBoolean(5),
                    rs.getTimestamp(6)?.time,
                    rs.getTimestamp(7).time,
                    rs.getBoolean(9),
                )
            }.firstOrNull()?.takeIf { deviceId == null || it.principal.deviceId.toString() == deviceId }
                ?: throw ApiException(HttpStatusCode.Unauthorized, ApiErrors.UNAUTHORIZED)
            if (row.revoked) return@inTx null
            val now = clock.millis()
            if (row.kind == DeviceKinds.WEB && !row.remembered && now - (row.lastSeen ?: row.createdAt) >= webIdleMillis) {
                c.update("update device set revoked_at = ? where id = ? and revoked_at is null", ts(now), row.principal.deviceId)
                return@inTx null
            }
            if (row.lastSeen == null || now - row.lastSeen >= LAST_SEEN_STEP_MILLIS) {
                c.update("update device set last_seen_at = ? where id = ?", ts(now), row.principal.deviceId)
            }
            row.principal
        }
        return principal ?: throw ApiException(HttpStatusCode.Unauthorized, ApiErrors.DEVICE_REVOKED)
    }

    /** Как [authenticate], но только приложение: вкладка не подтверждает входы и не зовёт в семью. */
    suspend fun authenticateApp(call: ApplicationCall): DevicePrincipal = authenticate(call).also {
        if (it.kind != DeviceKinds.APP) throw ApiException(HttpStatusCode.Forbidden, ApiErrors.FORBIDDEN)
    }

    /** Отзывает простаивающие вкладки и подключения Claude семьи [familyId], даже те, что больше не придут сами. */
    fun revokeIdle(c: Connection, familyId: UUID) {
        val now = clock.millis()
        c.update(
            """update device set revoked_at = ? where revoked_at is null and id in (select id from device
               where family_id = ? and revoked_at is null
               and (kind = 'web' and not remembered and coalesce(last_seen_at, created_at) <= ? or kind = 'ai' and coalesce(last_seen_at, created_at) <= ?)
               order by id for update)""",
            ts(now), familyId, ts(now - webIdleMillis), ts(now - AI_IDLE_MILLIS),
        )
    }

    private class Row(val principal: DevicePrincipal, val revoked: Boolean, val lastSeen: Long?, val createdAt: Long, val remembered: Boolean) {
        val kind: String get() = principal.kind
    }

    companion object {
        internal const val LAST_SEEN_STEP_MILLIS = 60_000L

        /** Простой вкладки без cookie (веб до 1.3.3) до отзыва. */
        const val WEB_IDLE_MILLIS = 30L * 24 * 3_600_000

        /** Простой подключения Claude до отзыва. Его токены проверяет не этот класс, а `oauth`. */
        const val AI_IDLE_MILLIS = 90L * 24 * 3_600_000
    }
}
