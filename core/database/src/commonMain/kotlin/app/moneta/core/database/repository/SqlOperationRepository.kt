package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.internal.WriteScope
import app.moneta.core.database.internal.insertOperationRow
import app.moneta.core.database.internal.toDb
import app.moneta.core.database.internal.toDbDate
import app.moneta.core.database.internal.toLocalDate
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.common.shareLatest
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OccurrenceState
import app.moneta.core.model.repository.DeletedOperation
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.tag.TagId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class SqlOperationRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher),
) : OperationRepository {
    private val queries get() = database.operationQueries

    private fun query(filter: OperationFilter): Flow<List<Operation>> = queries.selectFiltered(
        accountId = filter.accountId?.value?.toString(),
        categoryId = filter.categoryId?.value?.toString(),
        onlyUncategorized = filter.onlyUncategorized.toDb(),
        payeeId = filter.payeeId?.value?.toString(),
        fromDate = filter.from?.toDbDate(),
        toDate = filter.to?.toDbDate(),
        kind = filter.kind?.name,
        tagId = filter.tagId?.value?.toString(),
    ).asFlow().map { query ->
        withContext(dispatcher) {
            val rows = query.executeAsList()
            val tagsByOperation = queries.selectAllTags().executeAsList()
                .groupBy({ it.operation_id }, { TagId(it.tag_id.toUuid()) })
            rows.map { it.toDomain(tagsByOperation[it.id].orEmpty().toSet()) }
        }
    }

    private val all: Flow<List<Operation>> by lazy { query(OperationFilter()).shareLatest(scope) }

    override fun observeOperations(filter: OperationFilter): Flow<List<Operation>> =
        if (filter == OperationFilter()) all else query(filter)

    override fun observeOperation(id: OperationId): Flow<Operation?> {
        val key = id.value.toString()
        val row = queries.selectById(key).asFlow().mapToOneOrNull(dispatcher)
        val tags = queries.selectTagsFor(key).asFlow().mapToList(dispatcher)
        return combine(row, tags) { operationRow, tagIds ->
            operationRow?.toDomain(tagIds.map { TagId(it.toUuid()) }.toSet())
        }
    }

    override suspend fun create(
        input: OperationInput,
        externalRef: ExternalRef?,
        originalPayee: String?,
        recurringOperationId: RecurringOperationId?,
    ): OperationId {
        val id = idGenerator.newId()
        writer.write {
            insertOperationRow(id.toString(), NewOperation(input, externalRef, originalPayee, recurringOperationId))
        }
        return OperationId(id)
    }

    override suspend fun createAll(items: List<NewOperation>): List<OperationId> {
        val ids = items.map { idGenerator.newId() }
        writer.write {
            items.forEachIndexed { index, item -> insertOperationRow(ids[index].toString(), item) }
        }
        return ids.map { OperationId(it) }
    }

    override suspend fun update(id: OperationId, input: OperationInput) {
        writer.write { updateRow(id, input) }
    }

    override suspend fun updateAll(items: Map<OperationId, OperationInput>) {
        if (items.isEmpty()) return
        writer.write { items.forEach { (id, input) -> updateRow(id, input) } }
    }

    override suspend fun change(ids: Set<OperationId>, change: (Operation) -> OperationInput?): List<Operation> {
        if (ids.isEmpty()) return emptyList()
        return writer.write {
            ids.mapNotNull { id ->
                val key = id.value.toString()
                val row = queries.selectById(key).executeAsOneOrNull() ?: return@mapNotNull null
                val current = row.toDomain(queries.selectTagsFor(key).executeAsList().map { TagId(it.toUuid()) }.toSet())
                change(current)?.let { input ->
                    updateRow(id, input)
                    current
                }
            }
        }
    }

    private fun WriteScope.updateRow(id: OperationId, input: OperationInput) {
        val key = id.value.toString()
        val existing = queries.selectById(key).executeAsOneOrNull() ?: throw DomainException.NotFound("Operation", key)
        database.validateDetails(input.details, input.tagIds)
        val columns = input.details.toColumns()
        val keepsReconciled = existing.reconciled == 1L && existing.date == input.date.toDbDate() &&
            existing.outcome_account_id == columns.outcomeAccountId &&
            existing.outcome_amount == columns.outcomeAmount &&
            existing.income_account_id == columns.incomeAccountId &&
            existing.income_amount == columns.incomeAmount
        queries.update(
            kind = columns.kind,
            date = input.date.toDbDate(),
            outcomeAccountId = columns.outcomeAccountId,
            outcomeAmount = columns.outcomeAmount,
            incomeAccountId = columns.incomeAccountId,
            incomeAmount = columns.incomeAmount,
            categoryId = columns.categoryId,
            payeeId = columns.payeeId,
            comment = input.comment,
            originalAmount = columns.originalAmount,
            originalCurrency = columns.originalCurrency,
            conversionSource = columns.conversionSource,
            reconciled = if (keepsReconciled) 1L else 0L,
            updatedAt = now,
            id = key,
        )
        queries.deleteTagsFor(key)
        input.tagIds.forEach { queries.insertTag(key, it.value.toString()) }
        logChange(EntityType.OPERATION, key, ChangeType.UPDATE)
    }

    override suspend fun markReconciled(ids: Set<OperationId>) {
        if (ids.isEmpty()) return
        writer.write {
            ids.forEach { id ->
                val key = id.value.toString()
                val row = queries.selectById(key).executeAsOneOrNull()
                if (row == null || row.reconciled == 1L) return@forEach
                queries.markReconciled(now, key)
                logChange(EntityType.OPERATION, key, ChangeType.UPDATE)
            }
        }
    }

    override suspend fun setReconciled(
        ids: Set<OperationId>,
        reconciled: Boolean,
        accept: (Operation) -> Boolean,
    ): Set<OperationId> {
        if (ids.isEmpty()) return emptySet()
        val mark = if (reconciled) 1L else 0L
        return writer.write {
            ids.filterTo(mutableSetOf()) { id ->
                val key = id.value.toString()
                val row = queries.selectById(key).executeAsOneOrNull()
                if (row == null || row.reconciled == mark) return@filterTo false
                val current = row.toDomain(queries.selectTagsFor(key).executeAsList().map { TagId(it.toUuid()) }.toSet())
                if (!accept(current)) return@filterTo false
                queries.setReconciled(mark, now, key)
                logChange(EntityType.OPERATION, key, ChangeType.UPDATE)
                true
            }
        }
    }

    override suspend fun delete(id: OperationId) {
        val key = id.value.toString()
        writer.write {
            queries.selectById(key).executeAsOneOrNull() ?: throw DomainException.NotFound("Operation", key)
            queries.softDelete(now, now, key)
            logChange(EntityType.OPERATION, key, ChangeType.DELETE)
        }
    }

    override suspend fun restore(id: OperationId) {
        val key = id.value.toString()
        writer.write {
            val row = queries.selectByIdIncludingDeleted(key).executeAsOneOrNull()
                ?: throw DomainException.NotFound("Operation", key)
            if (row.deleted_at == null) return@write
            val tagIds = queries.selectTagsFor(key).executeAsList().map { TagId(it.toUuid()) }.toSet()
            database.validateDetails(row.toDomain(tagIds).details, tagIds)
            queries.restore(now, key)
            logChange(EntityType.OPERATION, key, ChangeType.UPDATE)
        }
    }

    override suspend fun deleteAll(ids: Set<OperationId>, accept: (Operation) -> Boolean): List<DeletedOperation> {
        if (ids.isEmpty()) return emptyList()
        return writer.write {
            ids.mapNotNull { id ->
                val key = id.value.toString()
                if (stored(key)?.takeIf { it.meta.deletedAt == null && accept(it) } == null) return@mapNotNull null
                queries.softDelete(now, now, key)
                logChange(EntityType.OPERATION, key, ChangeType.DELETE)
                val occurrences = database.recurringOccurrenceQueries.selectByOperation(key).executeAsList()
                    .map { OccurrenceKey(RecurringOperationId(it.recurring_operation_id.toUuid()), it.date.toLocalDate()) }
                stored(key)?.let { DeletedOperation(it, occurrences) }
            }
        }
    }

    override suspend fun restoreAll(deleted: List<DeletedOperation>): Set<OperationId> {
        if (deleted.isEmpty()) return emptySet()
        return writer.write {
            deleted.mapNotNullTo(mutableSetOf()) { (left, occurrences) ->
                val key = left.id.value.toString()
                if (left.meta.deletedAt == null || stored(key) != left) return@mapNotNullTo null
                if (occurrences.any { postedByAnother(it, key) }) return@mapNotNullTo null
                try {
                    database.validateDetails(left.details, left.tagIds)
                } catch (_: DomainException) {
                    return@mapNotNullTo null
                }
                queries.restore(now, key)
                logChange(EntityType.OPERATION, key, ChangeType.UPDATE)
                left.id
            }
        }
    }

    /** The occurrence is now posted with a live operation other than [key]. */
    private fun postedByAnother(occurrence: OccurrenceKey, key: String): Boolean {
        val row = database.recurringOccurrenceQueries
            .selectByKey(occurrence.recurringOperationId.value.toString(), occurrence.date.toDbDate())
            .executeAsOneOrNull() ?: return false
        val other = row.operation_id
        return row.deleted_at == null && row.state == OccurrenceState.POSTED.name && other != null && other != key &&
            queries.selectById(other).executeAsOneOrNull() != null
    }

    /** The row with its tags, a soft-deleted one too. */
    private fun stored(key: String): Operation? = queries.selectByIdIncludingDeleted(key).executeAsOneOrNull()
        ?.toDomain(queries.selectTagsFor(key).executeAsList().map { TagId(it.toUuid()) }.toSet())

    override suspend fun findByExternalRef(ref: ExternalRef): Operation? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()?.let { row ->
            row.toDomain(queries.selectTagsFor(row.id).executeAsList().map { TagId(it.toUuid()) }.toSet())
        }
    }
}
