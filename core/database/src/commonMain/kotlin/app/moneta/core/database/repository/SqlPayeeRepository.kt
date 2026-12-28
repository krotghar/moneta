package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.internal.externalRefOf
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.payee.PayeeMerge
import app.moneta.core.model.payee.PayeeUnmerge
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.PayeeRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.time.Instant
import app.moneta.core.database.Payee as PayeeRow

internal class SqlPayeeRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : PayeeRepository {
    private val queries get() = database.payeeQueries

    override fun observePayees(): Flow<List<Payee>> =
        queries.selectAll().asFlow().mapToList(dispatcher)
            .map { rows -> rows.map { it.toAlive() }.sortedByName { it.name } }
            // The query depends on operations too: most of their writes leave the payees as they were.
            .distinctUntilChanged()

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

    override suspend fun restore(id: PayeeId) {
        val key = id.value.toString()
        writer.write {
            val row = queries.selectByIdIncludingDeleted(key).executeAsOneOrNull()
                ?: throw DomainException.NotFound("Payee", key)
            if (row.deleted_at == null) return@write
            if (queries.selectAll().executeAsList().any { it.id != key && sameName(it.name, row.name) }) throw DomainException.NameTaken(row.name)
            queries.restore(now, key)
            logChange(EntityType.PAYEE, key, ChangeType.UPDATE)
        }
    }

    override suspend fun merge(from: PayeeId, into: PayeeId): PayeeMerge {
        if (from == into) throw DomainException.InvalidInput("Payee cannot be merged into itself")
        val fromKey = from.value.toString()
        val intoKey = into.value.toString()
        return writer.write {
            val fromRow = queries.selectById(fromKey).executeAsOneOrNull() ?: throw DomainException.NotFound("Payee", fromKey)
            val intoRow = queries.selectById(intoKey).executeAsOneOrNull() ?: throw DomainException.PayeeGone(intoKey)
            val namesakes = queries.selectAll().executeAsList().filter { it.id != fromKey && sameName(it.name, fromRow.name) }
            val operationKeys = queries.selectOperationIds(fromKey).executeAsList()
            val ruleKeys = queries.selectRecurringIds(fromKey).executeAsList()
            // Deleted rows move too: «Вернуть» would bring the merged payee back with the operation.
            operationKeys.forEach { id ->
                queries.reassignOperation(intoKey, now, id)
                logChange(EntityType.OPERATION, id, ChangeType.UPDATE)
            }
            ruleKeys.forEach { id ->
                queries.reassignRecurring(intoKey, now, id)
                logChange(EntityType.RECURRING_OPERATION, id, ChangeType.UPDATE)
            }
            // The import key follows the payee, or a re-import takes the duplicate for one deleted by hand. The key is
            // unique, so the duplicate gives it up first, and its change is logged first.
            val intoRef = queries.selectExternal(intoKey).executeAsOne()
            val movesKey = fromRow.external_id != null && intoRef.external_id == null
            if (movesKey) queries.setExternal(null, null, now, fromKey)
            queries.softDelete(now, now, fromKey)
            logChange(EntityType.PAYEE, fromKey, ChangeType.DELETE)
            if (movesKey) queries.setExternal(fromRow.external_source, fromRow.external_id, now, intoKey)
            if (intoRow.deleted_at != null) queries.restore(now, intoKey)
            if (movesKey || intoRow.deleted_at != null) logChange(EntityType.PAYEE, intoKey, ChangeType.UPDATE)
            PayeeMerge(
                from = from,
                into = into,
                operations = operationKeys.mapTo(mutableSetOf()) { OperationId(it.toUuid()) },
                rules = ruleKeys.mapTo(mutableSetOf()) { RecurringOperationId(it.toUuid()) },
                movedKey = if (movesKey) externalRefOf(fromRow.external_source, fromRow.external_id) else null,
                namesakes = namesakes.mapTo(mutableSetOf()) { PayeeId(it.id.toUuid()) },
                intoDeletedAt = intoRow.deleted_at?.let(Instant::fromEpochMilliseconds),
            )
        }
    }

    override suspend fun unmerge(merge: PayeeMerge): PayeeUnmerge {
        val fromKey = merge.from.value.toString()
        val intoKey = merge.into.value.toString()
        return writer.write {
            val from = queries.selectByIdIncludingDeleted(fromKey).executeAsOneOrNull()
                ?: throw DomainException.NotFound("Payee", fromKey)
            if (from.deleted_at != null) {
                val taken = queries.selectAll().executeAsList()
                    .any { it.id != fromKey && sameName(it.name, from.name) && PayeeId(it.id.toUuid()) !in merge.namesakes }
                if (taken) throw DomainException.NameTaken(from.name)
            }
            // The key is unique: `into` gives it up first.
            val movedKey = merge.movedKey
            val into = queries.selectByIdIncludingDeleted(intoKey).executeAsOneOrNull()
            val returnsKey = movedKey != null && into != null && from.external_id == null &&
                externalRefOf(into.external_source, into.external_id) == movedKey
            merge.intoDeletedAt?.takeIf { into != null && into.deleted_at == null }?.let {
                queries.softDelete(it.toEpochMilliseconds(), now, intoKey)
                logChange(EntityType.PAYEE, intoKey, ChangeType.DELETE)
            }
            if (returnsKey) {
                queries.setExternal(null, null, now, intoKey)
                logChange(EntityType.PAYEE, intoKey, ChangeType.UPDATE)
                queries.setExternal(movedKey.source.name, movedKey.id, now, fromKey)
            }
            if (from.deleted_at != null) queries.restore(now, fromKey)
            if (from.deleted_at != null || returnsKey) logChange(EntityType.PAYEE, fromKey, ChangeType.UPDATE)

            var returned = 0
            var skipped = 0
            merge.operations.forEach { id ->
                val key = id.value.toString()
                when (database.operationQueries.selectByIdIncludingDeleted(key).executeAsOneOrNull()?.payee_id) {
                    intoKey -> {
                        queries.reassignOperation(fromKey, now, key)
                        logChange(EntityType.OPERATION, key, ChangeType.UPDATE)
                        returned++
                    }
                    fromKey -> Unit
                    else -> skipped++
                }
            }
            merge.rules.forEach { id ->
                val key = id.value.toString()
                when (database.recurringOperationQueries.selectByIdIncludingDeleted(key).executeAsOneOrNull()?.payee_id) {
                    intoKey -> {
                        queries.reassignRecurring(fromKey, now, key)
                        logChange(EntityType.RECURRING_OPERATION, key, ChangeType.UPDATE)
                        returned++
                    }
                    fromKey -> Unit
                    else -> skipped++
                }
            }
            PayeeUnmerge(returned, skipped)
        }
    }

    override suspend fun findByExternalRef(ref: ExternalRef): Payee? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()
            ?.let { row -> queries.selectById(row.id).executeAsOneOrNull()?.toAlive() ?: row.toDomain() }
    }

    override suspend fun findByName(name: String): PayeeId? = withContext(dispatcher) {
        queries.selectAll().executeAsList()
            .firstOrNull { sameName(it.name, name) }
            ?.let { PayeeId(it.id.toUuid()) }
    }

    private fun PayeeRow.toAlive(): Payee = copy(deleted_at = null).toDomain()

    private fun requireNotBlank(name: String) {
        if (name.trim().isEmpty()) throw DomainException.InvalidInput("Payee name must not be blank")
    }
}
