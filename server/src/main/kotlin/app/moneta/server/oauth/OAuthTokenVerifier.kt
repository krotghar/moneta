package app.moneta.server.oauth

import app.moneta.connector.ConnectorPrincipal
import app.moneta.connector.ConnectorTokenVerifier
import app.moneta.server.auth.DeviceAuth
import app.moneta.server.auth.TokenHasher
import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.db.update
import app.moneta.server.millis
import app.moneta.server.ts
import io.ktor.util.AttributeKey
import java.util.UUID
import kotlin.time.Clock

/** Проверка токенов для `/mcp`: лежит в `Application.attributes`, только когда коннектор включён. */
val ConnectorTokenVerifierKey = AttributeKey<ConnectorTokenVerifier>("ConnectorTokenVerifier")

internal class OAuthTokenVerifier(
    private val db: Db,
    private val clock: Clock,
    private val addresses: OAuthAddresses,
) : ConnectorTokenVerifier {
    override val resourceMetadataUrl: String get() = addresses.resourceMetadata

    override suspend fun verify(accessToken: String): ConnectorPrincipal? = db.inTx { c ->
        val now = clock.millis()
        val row = c.query(
            """select d.family_id, d.member_id, d.id, d.last_seen_at, d.created_at, o.redirect_uris[1]
               from oauth_token t join device d on d.id = t.device_id join oauth_client o on o.id = t.client_id
               where t.token_hash = ? and t.kind = 'access' and t.expires_at > ? and t.resource = ?
               and d.kind = 'ai' and d.revoked_at is null""",
            TokenHasher.hash(accessToken), ts(now), addresses.resource,
        ) { rs ->
            Row(
                ConnectorPrincipal(
                    rs.getObject(1, UUID::class.java),
                    rs.getObject(2, UUID::class.java),
                    rs.getObject(3, UUID::class.java),
                    // Все адреса регистрации — одного помощника.
                    confirmWrites = RedirectUri.parse(rs.getString(6))?.assistant?.confirmWrites ?: true,
                ),
                rs.getTimestamp(4)?.time,
                rs.getTimestamp(5).time,
            )
        }.firstOrNull() ?: return@inTx null
        val deviceId = row.principal.deviceId
        if (now - (row.lastSeen ?: row.createdAt) >= DeviceAuth.AI_IDLE_MILLIS) {
            c.update("update device set revoked_at = ? where id = ? and revoked_at is null", ts(now), deviceId)
            return@inTx null
        }
        if (row.lastSeen == null || now - row.lastSeen >= DeviceAuth.LAST_SEEN_STEP_MILLIS) {
            c.update("update device set last_seen_at = ? where id = ?", ts(now), deviceId)
        }
        row.principal
    }

    private class Row(val principal: ConnectorPrincipal, val lastSeen: Long?, val createdAt: Long)
}
