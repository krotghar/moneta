package app.moneta.core.model.repository

import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import kotlinx.coroutines.flow.Flow

interface PayeeRepository {
    fun observePayees(): Flow<List<Payee>>
    suspend fun create(name: String, externalRef: ExternalRef? = null): PayeeId
    suspend fun rename(id: PayeeId, name: String)
    suspend fun delete(id: PayeeId)

    /**
     * Moves every operation, debt and recurring rule of [from] (deleted ones too) to [into] and deletes [from], in one
     * write. The import key of [from] goes to [into] when [into] has none. Throws `InvalidInput` when both are the same.
     */
    suspend fun merge(from: PayeeId, into: PayeeId)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Payee?

    /** Case-insensitive, Unicode-aware. */
    suspend fun findByName(name: String): PayeeId?
}
