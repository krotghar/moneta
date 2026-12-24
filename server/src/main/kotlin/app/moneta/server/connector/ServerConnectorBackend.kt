package app.moneta.server.connector

import app.moneta.connector.ConnectorAccessRevokedException
import app.moneta.connector.ConnectorBackend
import app.moneta.connector.ConnectorPrincipal
import app.moneta.server.auth.DevicePrincipal
import app.moneta.server.db.Db
import app.moneta.server.db.query
import app.moneta.server.rates.RatesRepository
import app.moneta.server.sync.SyncService
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.MemberDto
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RatesResponse
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.merge.SyncRecord
import java.util.UUID

/** Синк коннектора прямо из процесса сервера: перед каждым вызовом проверяется, что устройство живо и своё. */
class ServerConnectorBackend(
    private val db: Db,
    private val sync: SyncService,
    private val rates: RatesRepository,
) : ConnectorBackend {

    override suspend fun pull(principal: ConnectorPrincipal, after: Long, limit: Int): PullResponse =
        sync.pull(device(principal), after, limit)

    override suspend fun push(principal: ConnectorPrincipal, records: List<SyncRecord>): PushResponse =
        sync.push(device(principal), records)

    override suspend fun rates(principal: ConnectorPrincipal, after: Long, limit: Int): RatesResponse {
        device(principal)
        return rates.page(after, limit)
    }

    override suspend fun family(principal: ConnectorPrincipal): FamilyResponse {
        device(principal)
        return db.inTx { c ->
            val name = c.query("select name from family where id = ?", principal.familyId) { it.getString(1) }.single()
            val members = c.query(
                "select id, name, role, created_at from member where family_id = ? order by created_at, id",
                principal.familyId,
            ) { MemberDto(it.getObject(1, UUID::class.java).toString(), it.getString(2), Role.valueOf(it.getString(3)), it.getTimestamp(4).time) }
            // Устройства коннектору не нужны.
            FamilyResponse(principal.familyId.toString(), name, members, emptyList(), principal.deviceId.toString())
        }
    }

    private suspend fun device(principal: ConnectorPrincipal): DevicePrincipal = db.inTx { c ->
        c.query(
            """select m.role, d.kind from device d join member m on m.id = d.member_id
               where d.id = ? and d.member_id = ? and d.family_id = ? and d.revoked_at is null""",
            principal.deviceId, principal.memberId, principal.familyId,
        ) { DevicePrincipal(principal.deviceId, principal.memberId, principal.familyId, Role.valueOf(it.getString(1)), it.getString(2)) }
            .firstOrNull()
    } ?: throw ConnectorAccessRevokedException()
}
