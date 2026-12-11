package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.repository.PayeeRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import app.moneta.core.database.Payee as PayeeRow

internal class SqlPayeeRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : PayeeRepository {
    private val queries get() = database.payeeQueries

    override fun observePayees(): Flow<List<Payee>> =
        queries.selectAll().asFlow().mapToList(dispatcher).map { rows -> rows.map { it.toDomain() }.sortedByName { it.name } }

    override suspend fun create(name: String, externalRef: ExternalRef?): PayeeId {
        requireNotBlank(name)
        val id = idGenerator.newId()
        writer.write {
            queries.insert(
                PayeeRow(
                    id = id.toString(),
                    name = name,
                    external_source = externalRef?.source?.name,
                    external_id = externalRef?.id,
                    created_at = now,
                    updated_at = now,
                    deleted_at = null,
                    author_id = authorId,
                ),
            )
            logChange(EntityType.PAYEE, id.toString(), ChangeType.CREATE)
        }
        return PayeeId(id)
    }

    override suspend fun rename(id: PayeeId, name: String) {
        requireNotBlank(name)
        val key = id.value.toString()
        writer.write {
            database.requirePayee(key)
            queries.rename(name, now, key)
            logChange(EntityType.PAYEE, key, ChangeType.UPDATE)
        }
    }

    override suspend fun delete(id: PayeeId) {
        val key = id.value.toString()
        writer.write {
            database.requirePayee(key)
            if (queries.countLiveReferences(key).executeAsOne() > 0) {
                throw DomainException.Conflict("Payee $key is referenced by live operations")
            }
            queries.softDelete(now, now, key)
            logChange(EntityType.PAYEE, key, ChangeType.DELETE)
        }
    }

    override suspend fun merge(from: PayeeId, into: PayeeId) {
        if (from == into) throw DomainException.InvalidInput("Payee cannot be merged into itself")
        val fromKey = from.value.toString()
        val intoKey = into.value.toString()
        writer.write {
            database.requirePayee(fromKey)
            database.requirePayee(intoKey)
            // Deleted rows move too: «Вернуть» restores an operation only with a live payee.
            queries.selectOperationIds(fromKey).executeAsList().forEach { id ->
                queries.reassignOperation(intoKey, now, id)
                logChange(EntityType.OPERATION, id, ChangeType.UPDATE)
            }
            queries.selectRecurringIds(fromKey).executeAsList().forEach { id ->
                queries.reassignRecurring(intoKey, now, id)
                logChange(EntityType.RECURRING_OPERATION, id, ChangeType.UPDATE)
            }
            // The import key follows the payee, or a re-import takes the duplicate for one deleted by hand. The key is
            // unique, so the duplicate gives it up first, and its change is logged first.
            val fromRef = queries.selectExternal(fromKey).executeAsOne()
            val intoRef = queries.selectExternal(intoKey).executeAsOne()
            val movesKey = fromRef.external_id != null && intoRef.external_id == null
            if (movesKey) queries.setExternal(null, null, now, fromKey)
            queries.softDelete(now, now, fromKey)
            logChange(EntityType.PAYEE, fromKey, ChangeType.DELETE)
            if (movesKey) {
                queries.setExternal(fromRef.external_source, fromRef.external_id, now, intoKey)
                logChange(EntityType.PAYEE, intoKey, ChangeType.UPDATE)
            }
        }
    }

    override suspend fun findByExternalRef(ref: ExternalRef): Payee? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun findByName(name: String): PayeeId? = withContext(dispatcher) {
        val wanted = name.trim().lowercase()
        queries.selectAll().executeAsList()
            .firstOrNull { it.name.trim().lowercase() == wanted }
            ?.let { PayeeId(it.id.toUuid()) }
    }

    private fun requireNotBlank(name: String) {
        if (name.trim().isEmpty()) throw DomainException.InvalidInput("Payee name must not be blank")
    }
}
