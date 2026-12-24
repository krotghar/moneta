package app.moneta.server.oauth

import app.moneta.server.auth.DeviceAuth
import app.moneta.server.auth.TokenGenerator
import app.moneta.server.auth.TokenHasher
import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.millis
import app.moneta.server.ts
import app.moneta.sync.protocol.api.DeviceKinds
import org.slf4j.LoggerFactory
import java.security.MessageDigest
import java.sql.Connection
import java.sql.SQLException
import java.util.Base64
import java.util.UUID
import kotlin.time.Clock

/** Проверенный запрос на вход: ждёт подтверждения телефоном. */
internal class Authorization(val clientId: String, val redirect: RedirectUri, val codeChallenge: String, val state: String?) {
    /** Код вводили в приложении, которое не покажет, кто подключается: страница просит его обновить. */
    @Volatile
    var outdatedApp = false
}

/** Кем представился клиент; [secret] есть только у приложения Gemini. */
internal class ClientCredentials(val id: String, val secret: String?)

internal enum class OAuthError(val code: String) {
    INVALID_REQUEST("invalid_request"),
    INVALID_CLIENT("invalid_client"),
    INVALID_GRANT("invalid_grant"),
    INVALID_TARGET("invalid_target"),
    UNSUPPORTED_GRANT_TYPE("unsupported_grant_type"),
    UNSUPPORTED_RESPONSE_TYPE("unsupported_response_type"),
    TEMPORARILY_UNAVAILABLE("temporarily_unavailable"),
    INVALID_REDIRECT_URI("invalid_redirect_uri"),
    INVALID_CLIENT_METADATA("invalid_client_metadata"),
}

/** Отказ — значение, а не исключение: гашение кода и отзыв устройства должны закоммититься. */
internal sealed interface TokenResult {
    class Issued(val accessToken: String, val refreshToken: String) : TokenResult

    class Refused(val error: OAuthError, val description: String) : TokenResult
}

internal class CodeExchange(
    val client: ClientCredentials?,
    val code: String,
    val redirectUri: String?,
    val codeVerifier: String?,
    val resource: String?,
)

/**
 * Клиенты, коды и токены входа помощников. Секреты хранятся только хешами.
 *
 * Порядок блокировок: клиент → код → семья → устройство (отзыв с телефона берёт семью, потом устройство и за ним
 * подключённые с него `ai`) → токены.
 */
internal class OAuthStore(
    private val db: Db,
    private val clock: Clock,
    private val tokens: TokenGenerator,
    private val addresses: OAuthAddresses,
) {
    private val log = LoggerFactory.getLogger(OAuthStore::class.java)

    class Client(val id: String, val issuedAt: Long, val secret: String?)

    suspend fun register(redirectUris: List<String>, withSecret: Boolean = false): Client = db.inTx { c ->
        val now = clock.millis()
        val openedBefore = ts(now - OPENED_CLIENT_GUARD_MILLIS)
        c.update(
            """delete from oauth_client where id in
               (select id from oauth_client where $DISPOSABLE_CLIENT and created_at <= ? for update skip locked)""",
            openedBefore, ts(now - UNUSED_CLIENT_TTL_MILLIS),
        )
        // Вытеснение вместо отказа: иначе чужой спам запер бы регистрацию. Клиенты с открытой страницей в предел не
        // входят: иначе они, сами неприкосновенные, вытесняли бы только что пришедших.
        val unused = c.query("select count(*) from oauth_client where $DISPOSABLE_CLIENT", openedBefore) { it.getLong(1) }.single()
        val excess = unused - MAX_UNUSED_CLIENTS + 1
        if (excess > 0) {
            c.update(
                """with oldest as materialized
                   (select id from oauth_client where $DISPOSABLE_CLIENT order by created_at, id limit ? for update skip locked)
                   delete from oauth_client using oldest where oauth_client.id = oldest.id""",
                openedBefore, excess,
            )
        }
        val id = tokens.oauthClientId()
        val secret = if (withSecret) tokens.oauthClientSecret() else null
        c.update(
            "insert into oauth_client (id, redirect_uris, created_at, secret_hash) values (?, ?, ?, ?)",
            id, c.createArrayOf("text", redirectUris.toTypedArray()), ts(now), secret?.let(TokenHasher::hash),
        )
        Client(id, now, secret)
    }

    /** Адреса возврата клиента; `null` — клиента нет. */
    suspend fun redirectUris(clientId: String): List<String>? = db.inTx { c ->
        c.query("select redirect_uris from oauth_client where id = ?", clientId) { rs ->
            (rs.getArray(1).array as Array<*>).map { it as String }
        }.firstOrNull()
    }

    /** Отмечает, что у клиента открыта страница с кодом; `false` — клиента уже удалили. */
    suspend fun markOpened(clientId: String): Boolean = db.inTx { c ->
        c.update("update oauth_client set opened_at = ? where id = ?", ts(clock.millis()), clientId) > 0
    }

    /** Код для подтверждённого входа; `null` — подтвердившее устройство отозвали или клиента уже удалили. */
    suspend fun createCode(authorization: Authorization, approver: UUID): String? = db.inTx { c ->
        val clientExists = c.query("select 1 from oauth_client where id = ? for key share", authorization.clientId) { 1 }.isNotEmpty()
        if (!clientExists) return@inTx null
        // Строка держится до конца транзакции: параллельный отзыв не проскочит между проверкой и выдачей кода.
        val approverActive =
            c.query("select 1 from device where id = ? and revoked_at is null for share", approver) { 1 }.isNotEmpty()
        if (!approverActive) return@inTx null
        val code = tokens.oauthCode()
        val now = clock.millis()
        c.update(
            """insert into oauth_code (code_hash, client_id, redirect_uri, code_challenge, resource, approver_device, created_at, expires_at)
               values (?, ?, ?, ?, ?, ?, ?, ?)""",
            TokenHasher.hash(code), authorization.clientId, authorization.redirect.value, authorization.codeChallenge,
            addresses.resource, approver, ts(now), ts(now + CODE_TTL_MILLIS),
        )
        code
    }

    suspend fun exchange(request: CodeExchange): TokenResult = db.inTx { c -> exchange(c, request) }.also { cleanUpAfter(it) }

    suspend fun refresh(client: ClientCredentials?, refreshToken: String, resource: String?): TokenResult =
        db.inTx { c -> refresh(c, client, refreshToken, resource) }.also { cleanUpAfter(it) }

    /** Отзывает устройство токена [token], если он выдан клиенту [client]; `false` — клиент не подтвердил себя. */
    suspend fun revoke(client: ClientCredentials, token: String): Boolean = db.inTx { c ->
        if (authenticate(c, client) == ClientCheck.WRONG_SECRET) return@inTx false
        c.query("select device_id from oauth_token where token_hash = ? and client_id = ?", TokenHasher.hash(token), client.id) {
            it.getObject(1, UUID::class.java)
        }.firstOrNull()?.let { revokeDevice(c, it) }
        true
    }

    private enum class ClientCheck { UNKNOWN, WRONG_SECRET, PUBLIC, WITH_SECRET }

    private fun authenticate(c: Connection, client: ClientCredentials?, lock: String = ""): ClientCheck {
        if (client == null) return ClientCheck.UNKNOWN
        val hash = c.query("select secret_hash from oauth_client where id = ? $lock", client.id) { Secret(it.getBytes(1)) }.firstOrNull()
        return when {
            hash == null -> ClientCheck.UNKNOWN
            hash.value == null -> ClientCheck.PUBLIC
            client.secret != null && MessageDigest.isEqual(TokenHasher.hash(client.secret), hash.value) -> ClientCheck.WITH_SECRET
            else -> ClientCheck.WRONG_SECRET
        }
    }

    private class Secret(val value: ByteArray?)

    private fun exchange(c: Connection, request: CodeExchange): TokenResult {
        val now = clock.millis()
        val client = authenticate(c, request.client, lock = "for no key update")
        if (client == ClientCheck.WRONG_SECRET) return unknownClient()
        val hash = TokenHasher.hash(request.code)
        val code = c.query(
            """select client_id, redirect_uri, code_challenge, resource, approver_device, expires_at, used_at is not null, device_id,
                      (select secret_hash is not null from oauth_client where id = oauth_code.client_id)
               from oauth_code where code_hash = ? for update""",
            hash,
        ) { rs ->
            Code(
                clientId = rs.getString(1),
                redirectUri = rs.getString(2),
                codeChallenge = rs.getString(3),
                resource = rs.getString(4),
                approver = rs.getObject(5, UUID::class.java),
                expiresAt = rs.getTimestamp(6).time,
                used = rs.getBoolean(7),
                deviceId = rs.getObject(8, UUID::class.java),
                needsSecret = rs.getBoolean(9),
            )
        }.firstOrNull()
        // Код клиента с секретом гасит только он сам: иначе утёкшим кодом можно было бы сорвать вход или отозвать Gemini.
        if (code != null && code.needsSecret && !(client == ClientCheck.WITH_SECRET && request.client?.id == code.clientId)) {
            return if (client == ClientCheck.UNKNOWN) unknownClient() else badGrant("code")
        }
        if (code != null) {
            if (code.used) {
                // Повтор значит, что код утёк: выданное по нему больше не действует (RFC 6749, 4.1.2).
                code.deviceId?.let { revokeDevice(c, it) }
            } else {
                c.update("update oauth_code set used_at = ? where code_hash = ?", ts(now), hash)
            }
        }
        if (client == ClientCheck.UNKNOWN) return unknownClient()
        if (code == null || code.used || code.clientId != request.client?.id || code.expiresAt <= now) return badGrant("code")
        if (request.redirectUri == null) return missing("redirect_uri")
        if (request.redirectUri != code.redirectUri) return badGrant("code")
        if (request.codeVerifier == null) return missing("code_verifier")
        if (!verifierMatches(request.codeVerifier, code.codeChallenge)) return badGrant("code")
        if (request.resource != null && !addresses.isResource(request.resource)) return wrongResource()

        val member = c.query("select family_id, member_id from device where id = ?", code.approver) {
            it.getObject(1, UUID::class.java) to it.getObject(2, UUID::class.java)
        }.single()
        // Семья раньше устройства, как в отзыве с телефона: вставка устройства всё равно её заблокирует.
        c.query("select 1 from family where id = ? for key share", member.first) { 1 }
        val approverActive =
            c.query("select 1 from device where id = ? and revoked_at is null for share", code.approver) { 1 }.isNotEmpty()
        if (!approverActive) return badGrant("code")

        val deviceId = UUID.randomUUID()
        val name = checkNotNull(RedirectUri.parse(code.redirectUri)).clientName
        c.update(
            "insert into device (id, family_id, member_id, name, token_hash, created_at, kind, approved_by) values (?, ?, ?, ?, null, ?, ?, ?)",
            deviceId, member.first, member.second, name, ts(now), DeviceKinds.AI, code.approver,
        )
        c.update("update oauth_code set device_id = ? where code_hash = ?", deviceId, hash)
        c.update("update oauth_client set used_at = ? where id = ? and used_at is null", ts(now), code.clientId)
        return issue(c, deviceId, code.clientId, code.resource, now)
    }

    private fun refresh(c: Connection, credentials: ClientCredentials?, refreshToken: String, resource: String?): TokenResult {
        val now = clock.millis()
        val client = authenticate(c, credentials)
        if (client == ClientCheck.UNKNOWN || client == ClientCheck.WRONG_SECRET) return unknownClient()
        val hash = TokenHasher.hash(refreshToken)
        val deviceId = c.query(
            "select device_id from oauth_token where token_hash = ? and kind = 'refresh' and client_id = ?", hash, credentials?.id,
        ) { it.getObject(1, UUID::class.java) }.firstOrNull() ?: return badGrant("refresh_token")
        // Обновления одного подключения идут по очереди: состояние токена читается только под этой блокировкой.
        val device = c.query(
            "select revoked_at is not null, coalesce(last_seen_at, created_at) from device where id = ? for update",
            deviceId,
        ) { DeviceState(it.getBoolean(1), it.getTimestamp(2).time) }.single()
        val token = c.query(
            """select t.client_id, t.resource, t.device_id, t.expires_at, t.used_at, t.parent_hash,
                      count(next.token_hash) > 0 and count(next.used_at) = 0
               from oauth_token t left join oauth_token next on next.parent_hash = t.token_hash
               where t.token_hash = ? group by t.token_hash""",
            hash,
        ) { rs ->
            Refresh(
                clientId = rs.getString(1),
                resource = rs.getString(2),
                deviceId = rs.getObject(3, UUID::class.java),
                expiresAt = rs.getTimestamp(4).time,
                usedAt = rs.getTimestamp(5)?.time,
                parentHash = rs.getBytes(6),
                onlyLastReplaced = rs.getBoolean(7),
            )
        }.firstOrNull() ?: return badGrant("refresh_token")
        val retry = token.usedAt != null && token.onlyLastReplaced && now - token.usedAt < REFRESH_RETRY_MILLIS
        if (token.usedAt != null && !retry) {
            // Кто из двоих вор, не узнать, поэтому доступ теряют оба (RFC 9700, 4.14.2).
            if (!device.revoked) log.info("OAuth refresh token reused, access revoked")
            revokeDevice(c, token.deviceId)
            return badGrant("refresh_token")
        }
        if (device.revoked) return badGrant("refresh_token")
        if (now - device.lastSeen >= DeviceAuth.AI_IDLE_MILLIS) {
            revokeDevice(c, token.deviceId)
            return badGrant("refresh_token")
        }
        // Адрес коннектора в настройках сменили: прежнее разрешение к новому не относится.
        if (token.expiresAt <= now || token.resource != addresses.resource) return badGrant("refresh_token")
        if (resource != null && !addresses.isResource(resource)) return wrongResource()

        if (client == ClientCheck.WITH_SECRET) return extend(c, token, refreshToken, hash, now)
        if (retry) log.info("OAuth refresh token repeated within the retry window")
        // При повторе срок окна не сдвигается: он идёт от первой замены.
        c.update("update oauth_token set used_at = ? where token_hash = ? and used_at is null", ts(now), hash)
        // Из пар, выданных на один токен, дальше живёт одна: предъявление другой покажет, что токен был у двоих.
        if (token.parentHash != null) {
            c.update("update oauth_token set used_at = ? where parent_hash = ? and used_at is null", ts(now), token.parentHash)
        }
        c.update("update device set last_seen_at = ? where id = ?", ts(now), token.deviceId)
        return issue(c, token.deviceId, token.clientId, token.resource, now, parentHash = hash)
    }

    /**
     * Обновление у клиента с секретом: refresh-токен остаётся прежним, продлевается только его срок. Так просит Google:
     * новый токен мог бы не дойти. Замену токена от кражи здесь заменяет секрет (RFC 9700, 4.14.2 — о клиентах без него).
     */
    private fun extend(c: Connection, token: Refresh, refreshToken: String, hash: ByteArray, now: Long): TokenResult.Issued {
        c.update("update oauth_token set expires_at = ? where token_hash = ?", ts(now + DeviceAuth.AI_IDLE_MILLIS), hash)
        c.update("update device set last_seen_at = ? where id = ?", ts(now), token.deviceId)
        val access = tokens.oauthAccessToken()
        insertToken(c, access, "access", token.deviceId, token.clientId, token.resource, now, ACCESS_TTL_MILLIS)
        return TokenResult.Issued(access, refreshToken)
    }

    private fun issue(c: Connection, deviceId: UUID, clientId: String, resource: String, now: Long, parentHash: ByteArray? = null): TokenResult.Issued {
        val access = tokens.oauthAccessToken()
        val refresh = tokens.oauthRefreshToken()
        insertToken(c, access, "access", deviceId, clientId, resource, now, ACCESS_TTL_MILLIS)
        insertToken(c, refresh, "refresh", deviceId, clientId, resource, now, DeviceAuth.AI_IDLE_MILLIS, parentHash)
        return TokenResult.Issued(access, refresh)
    }

    private fun insertToken(
        c: Connection,
        token: String,
        kind: String,
        deviceId: UUID,
        clientId: String,
        resource: String,
        now: Long,
        ttlMillis: Long,
        parentHash: ByteArray? = null,
    ) {
        c.update(
            """insert into oauth_token (token_hash, kind, device_id, client_id, resource, created_at, expires_at, parent_hash)
               values (?, ?, ?, ?, ?, ?, ?, ?)""",
            TokenHasher.hash(token), kind, deviceId, clientId, resource, ts(now), ts(now + ttlMillis), parentHash,
        )
    }

    private fun revokeDevice(c: Connection, deviceId: UUID) {
        c.update("update device set revoked_at = ? where id = ? and revoked_at is null", ts(clock.millis()), deviceId)
    }

    /** Отдельной транзакцией и без ошибки наружу: сбой уборки не должен отнять у клиента уже выданные токены. */
    private suspend fun cleanUpAfter(result: TokenResult) {
        if (result !is TokenResult.Issued) return
        try {
            db.inTx { c ->
                val now = clock.millis()
                c.update(
                    """delete from oauth_token where token_hash in (select token_hash from oauth_token
                       where (kind = 'access' or used_at is null) and expires_at <= ? or kind = 'refresh' and used_at <= ?
                       for update skip locked)""",
                    ts(now), ts(now - USED_REFRESH_TTL_MILLIS),
                )
                c.update(
                    """delete from oauth_code where code_hash in (select code_hash from oauth_code
                       where created_at <= ? for update skip locked)""",
                    ts(now - OLD_CODE_TTL_MILLIS),
                )
            }
        } catch (e: SQLException) {
            log.warn("OAuth cleanup failed: {}", e.sqlState)
        }
    }

    private fun unknownClient() = TokenResult.Refused(OAuthError.INVALID_CLIENT, "Unknown client")

    private fun badGrant(parameter: String) = TokenResult.Refused(OAuthError.INVALID_GRANT, "The $parameter is invalid, expired or revoked")

    private fun missing(parameter: String) = TokenResult.Refused(OAuthError.INVALID_REQUEST, "Missing $parameter")

    private fun wrongResource() = TokenResult.Refused(OAuthError.INVALID_TARGET, "Unknown resource")

    private class Code(
        val clientId: String,
        val redirectUri: String,
        val codeChallenge: String,
        val resource: String,
        val approver: UUID,
        val expiresAt: Long,
        val used: Boolean,
        val deviceId: UUID?,
        val needsSecret: Boolean,
    )

    private class Refresh(
        val clientId: String,
        val resource: String,
        val deviceId: UUID,
        val expiresAt: Long,
        val usedAt: Long?,
        val parentHash: ByteArray?,
        /** Токен заменён, а новыми парами, выданными вместо него, ещё не пользовались. */
        val onlyLastReplaced: Boolean,
    )

    private class DeviceState(val revoked: Boolean, val lastSeen: Long)

    companion object {
        const val CODE_TTL_MILLIS = 60_000L
        const val ACCESS_TTL_MILLIS = 3_600_000L
        const val MAX_UNUSED_CLIENTS = 1_000L

        /** Сколько принимается повтор заменённого refresh-токена: Claude ждёт ответ 30 секунд, и ответ мог потеряться. */
        const val REFRESH_RETRY_MILLIS = 60_000L

        /** Дольше, чем живут код на странице и код авторизации вместе. */
        const val OPENED_CLIENT_GUARD_MILLIS = 15 * 60_000L

        /** Клиент, которого можно удалить: ни разу не вошёл и страница у него не открыта. Параметр — граница `opened_at`. */
        private const val DISPOSABLE_CLIENT = "used_at is null and (opened_at is null or opened_at <= ?)"
        private const val DAY_MILLIS = 24 * 3_600_000L
        const val UNUSED_CLIENT_TTL_MILLIS = DAY_MILLIS
        private const val OLD_CODE_TTL_MILLIS = DAY_MILLIS
        private const val USED_REFRESH_TTL_MILLIS = 90 * DAY_MILLIS
    }
}

private val CODE_VERIFIER = Regex("[A-Za-z0-9._~-]{43,128}")

/** PKCE S256 (RFC 7636). */
internal fun verifierMatches(verifier: String, challenge: String): Boolean {
    if (!CODE_VERIFIER.matches(verifier)) return false
    val actual = Base64.getUrlEncoder().withoutPadding().encodeToString(TokenHasher.hash(verifier))
    return MessageDigest.isEqual(actual.toByteArray(Charsets.US_ASCII), challenge.toByteArray(Charsets.US_ASCII))
}
