package app.moneytracker.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.internal.ChangeType
import app.moneytracker.core.database.internal.EntityType
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.internal.WriteScope
import app.moneytracker.core.database.internal.toDb
import app.moneytracker.core.database.internal.toDbDate
import app.moneytracker.core.database.internal.toUuid
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.IdGenerator
import app.moneytracker.core.model.operation.NewOperation
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationFilter
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.recurring.RecurringOperationId
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.core.model.tag.TagId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import app.moneytracker.core.database.Operation as OperationRow

internal class SqlOperationRepository(
    private val database: MoneyTrackerDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : OperationRepository {
    private val queries get() = database.operationQueries

    override fun observeOperations(filter: OperationFilter): Flow<List<Operation>> {
        val rows = queries.selectFiltered(
            accountId = filter.accountId?.value?.toString(),
            categoryId = filter.categoryId?.value?.toString(),
            onlyUncategorized = filter.onlyUncategorized.toDb(),
            payeeId = filter.payeeId?.value?.toString(),
            fromDate = filter.from?.toDbDate(),
            toDate = filter.to?.toDbDate(),
            tagId = filter.tagId?.value?.toString(),
        ).asFlow().mapToList(dispatcher)
        val tags = queries.selectAllTags().asFlow().mapToList(dispatcher)
        return combine(rows, tags) { operationRows, tagRows ->
            val tagsByOperation = tagRows.groupBy({ it.operation_id }, { TagId(it.tag_id.toUuid()) })
            operationRows.map { it.toDomain(tagsByOperation[it.id].orEmpty().toSet()) }
        }
    }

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
            insertOperation(id.toString(), NewOperation(input, externalRef, originalPayee, recurringOperationId))
        }
        return OperationId(id)
    }

    override suspend fun createAll(items: List<NewOperation>): List<OperationId> {
        val ids = items.map { idGenerator.newId() }
        writer.write {
            items.forEachIndexed { index, item -> insertOperation(ids[index].toString(), item) }
        }
        return ids.map { OperationId(it) }
    }

    override suspend fun update(id: OperationId, input: OperationInput) {
        val key = id.value.toString()
        writer.write {
            queries.selectById(key).executeAsOneOrNull() ?: throw DomainException.NotFound("Operation", key)
            database.validateDetails(input.details, input.tagIds)
            val columns = input.details.toColumns()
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
                updatedAt = now,
                id = key,
            )
            queries.deleteTagsFor(key)
            input.tagIds.forEach { queries.insertTag(key, it.value.toString()) }
            logChange(EntityType.OPERATION, key, ChangeType.UPDATE)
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

    override suspend fun findByExternalRef(ref: ExternalRef): Operation? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()?.let { row ->
            row.toDomain(queries.selectTagsFor(row.id).executeAsList().map { TagId(it.toUuid()) }.toSet())
        }
    }

    private fun WriteScope.insertOperation(key: String, item: NewOperation) {
        val input = item.input
        database.validateDetails(input.details, input.tagIds)
        val columns = input.details.toColumns()
        queries.insert(
            OperationRow(
                id = key,
                kind = columns.kind,
                date = input.date.toDbDate(),
                outcome_account_id = columns.outcomeAccountId,
                outcome_amount = columns.outcomeAmount,
                income_account_id = columns.incomeAccountId,
                income_amount = columns.incomeAmount,
                category_id = columns.categoryId,
                payee_id = columns.payeeId,
                comment = input.comment,
                recurring_operation_id = item.recurringOperationId?.value?.toString(),
                original_payee = item.originalPayee,
                external_source = item.externalRef?.source?.name,
                external_id = item.externalRef?.id,
                created_at = item.createdAt?.toEpochMilliseconds() ?: now,
                updated_at = now,
                deleted_at = null,
                author_id = authorId,
                original_amount = columns.originalAmount,
                original_currency = columns.originalCurrency,
                conversion_source = columns.conversionSource,
            ),
        )
        input.tagIds.forEach { queries.insertTag(key, it.value.toString()) }
        logChange(EntityType.OPERATION, key, ChangeType.CREATE)
    }
}
