package app.moneytracker.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.internal.ChangeType
import app.moneytracker.core.database.internal.EntityType
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.internal.toDbDate
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.IdGenerator
import app.moneytracker.core.model.recurring.RecurringOperation
import app.moneytracker.core.model.recurring.RecurringOperationId
import app.moneytracker.core.model.recurring.RecurringOperationInput
import app.moneytracker.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import app.moneytracker.core.database.Recurring_operation as RecurringOperationRow

internal class SqlRecurringOperationRepository(
    private val database: MoneyTrackerDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : RecurringOperationRepository {
    private val queries get() = database.recurringOperationQueries

    override fun observeRecurringOperations(): Flow<List<RecurringOperation>> =
        queries.selectAll().asFlow().mapToList(dispatcher).map { rows -> rows.map { it.toDomain() } }

    override suspend fun create(input: RecurringOperationInput, externalRef: ExternalRef?): RecurringOperationId {
        val id = idGenerator.newId()
        writer.write {
            database.validateDetails(input.details)
            val columns = input.details.toColumns()
            if (columns.originalAmount != null) {
                throw DomainException.InvalidInput("Recurring operations do not keep an original amount")
            }
            queries.insert(
                RecurringOperationRow(
                    id = id.toString(),
                    kind = columns.kind,
                    outcome_account_id = columns.outcomeAccountId,
                    outcome_amount = columns.outcomeAmount,
                    income_account_id = columns.incomeAccountId,
                    income_amount = columns.incomeAmount,
                    category_id = columns.categoryId,
                    payee_id = columns.payeeId,
                    comment = input.comment,
                    start_date = input.rule.startDate.toDbDate(),
                    end_date = input.rule.endDate?.toDbDate(),
                    interval_unit = input.rule.unit.name,
                    interval_step = input.rule.step.toLong(),
                    external_source = externalRef?.source?.name,
                    external_id = externalRef?.id,
                    created_at = now,
                    updated_at = now,
                    deleted_at = null,
                    author_id = authorId,
                ),
            )
            logChange(EntityType.RECURRING_OPERATION, id.toString(), ChangeType.CREATE)
        }
        return RecurringOperationId(id)
    }

    override suspend fun update(id: RecurringOperationId, input: RecurringOperationInput) {
        val key = id.value.toString()
        writer.write {
            queries.selectById(key).executeAsOneOrNull()
                ?: throw DomainException.NotFound("RecurringOperation", key)
            database.validateDetails(input.details)
            val columns = input.details.toColumns()
            if (columns.originalAmount != null) {
                throw DomainException.InvalidInput("Recurring operations do not keep an original amount")
            }
            queries.update(
                kind = columns.kind,
                outcomeAccountId = columns.outcomeAccountId,
                outcomeAmount = columns.outcomeAmount,
                incomeAccountId = columns.incomeAccountId,
                incomeAmount = columns.incomeAmount,
                categoryId = columns.categoryId,
                payeeId = columns.payeeId,
                comment = input.comment,
                startDate = input.rule.startDate.toDbDate(),
                endDate = input.rule.endDate?.toDbDate(),
                intervalUnit = input.rule.unit.name,
                intervalStep = input.rule.step.toLong(),
                updatedAt = now,
                id = key,
            )
            logChange(EntityType.RECURRING_OPERATION, key, ChangeType.UPDATE)
        }
    }

    override suspend fun delete(id: RecurringOperationId) {
        val key = id.value.toString()
        writer.write {
            queries.selectById(key).executeAsOneOrNull()
                ?: throw DomainException.NotFound("RecurringOperation", key)
            queries.softDelete(now, now, key)
            logChange(EntityType.RECURRING_OPERATION, key, ChangeType.DELETE)
        }
    }

    override suspend fun findByExternalRef(ref: ExternalRef): RecurringOperation? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()?.toDomain()
    }
}
