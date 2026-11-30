package app.moneytracker.core.model.repository

import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.payee.Payee
import app.moneytracker.core.model.payee.PayeeId
import kotlinx.coroutines.flow.Flow

interface PayeeRepository {
    fun observePayees(): Flow<List<Payee>>
    suspend fun create(name: String, externalRef: ExternalRef? = null): PayeeId
    suspend fun rename(id: PayeeId, name: String)
    suspend fun delete(id: PayeeId)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Payee?

    /** Case-insensitive, Unicode-aware. */
    suspend fun findByName(name: String): PayeeId?
}
