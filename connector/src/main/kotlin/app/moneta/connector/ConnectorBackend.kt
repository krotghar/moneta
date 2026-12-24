package app.moneta.connector

import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.PullResponse
import app.moneta.sync.protocol.api.PushResponse
import app.moneta.sync.protocol.api.RatesResponse
import app.moneta.sync.protocol.merge.SyncRecord

/** Синк внутри процесса от имени устройства [ConnectorPrincipal.deviceId]. */
interface ConnectorBackend {
    suspend fun pull(principal: ConnectorPrincipal, after: Long, limit: Int): PullResponse
    suspend fun push(principal: ConnectorPrincipal, records: List<SyncRecord>): PushResponse
    suspend fun rates(principal: ConnectorPrincipal, after: Long, limit: Int): RatesResponse
    suspend fun family(principal: ConnectorPrincipal): FamilyResponse
}

/** Устройство отозвано или не принадлежит этому участнику и семье. */
class ConnectorAccessRevokedException : Exception()
