package app.moneta.core.model.repository

import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.payee.PayeeMerge
import app.moneta.core.model.payee.PayeeUnmerge
import kotlinx.coroutines.flow.Flow

/**
 * A deleted payee that a live operation or rule refers to is alive everywhere here: another device may have deleted or
 * merged it without knowing of them. It is gone again once nothing refers to it.
 */
interface PayeeRepository {
    fun observePayees(): Flow<List<Payee>>
    suspend fun create(name: String, externalRef: ExternalRef? = null): PayeeId
    suspend fun rename(id: PayeeId, name: String)
    suspend fun delete(id: PayeeId)

    /**
     * Brings a soft-deleted payee back with the same id, creation time and import key; a live one stays as it is.
     *
     * @throws app.moneta.core.model.common.DomainException.NotFound for an unknown id.
     * @throws app.moneta.core.model.common.DomainException.NameTaken if a live payee has this name; nothing is written.
     */
    suspend fun restore(id: PayeeId)

    /**
     * Moves every operation, debt and recurring rule of [from] (deleted ones too) to [into] and deletes [from], in one
     * write. The import key of [from] goes to [into] when [into] has none. A deleted [into] becomes live for good. Throws `InvalidInput` when both are the same.
     */
    suspend fun merge(from: PayeeId, into: PayeeId): PayeeMerge

    /**
     * Takes [merge] back in one write: brings `from` back and gives it the rows that still point at `into`, whatever
     * else changed in them, and the import key if `into` still has it; `into` is deleted again if the merge had revived it. Rows whose payee was changed since are left alone
     * and counted as skipped.
     *
     * @throws app.moneta.core.model.common.DomainException.NotFound if `from` is unknown.
     * @throws app.moneta.core.model.common.DomainException.NameTaken if a payee took the name of `from` after the merge;
     * nothing is written.
     */
    suspend fun unmerge(merge: PayeeMerge): PayeeUnmerge

    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findByExternalRef(ref: ExternalRef): Payee?

    /** Case-insensitive, Unicode-aware. */
    suspend fun findByName(name: String): PayeeId?
}
