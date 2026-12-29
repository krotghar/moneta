package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.SelectWithLiveOperation
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.internal.WriteScope
import app.moneta.core.database.internal.insertOperationRow
import app.moneta.core.database.internal.toDbDate
import app.moneta.core.database.internal.toLocalDate
import app.moneta.core.database.internal.toUuid
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.recurring.KeptPayments
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OccurrenceState
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.ScheduleChange
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import app.moneta.core.database.Recurring_occurrence as RecurringOccurrenceRow
import app.moneta.core.database.Recurring_operation as RecurringOperationRow

internal class SqlRecurringOperationRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : RecurringOperationRepository {
    private val queries get() = database.recurringOperationQueries
    private val occurrenceQueries get() = database.recurringOccurrenceQueries

    override fun observeRecurringOperations(): Flow<List<RecurringOperation>> =
        queries.selectAll().asFlow().mapToList(dispatcher).map { rows -> rows.map { it.toDomain() } }

    override fun observeRecurringOperation(id: RecurringOperationId): Flow<RecurringOperation?> =
        queries.selectById(id.value.toString()).asFlow().mapToOneOrNull(dispatcher).map { it?.toDomain() }

    override suspend fun create(input: RecurringOperationInput, externalRef: ExternalRef?): RecurringOperationId {
        val id = idGenerator.newId()
        writer.write { insertRule(id.toString(), input, externalRef) }
        return RecurringOperationId(id)
    }

    private fun WriteScope.insertRule(key: String, input: RecurringOperationInput, externalRef: ExternalRef?) {
        database.validateDetails(input.details)
        val columns = input.details.toColumns()
        if (columns.originalAmount != null) {
            throw DomainException.InvalidInput("Recurring operations do not keep an original amount")
        }
        queries.insert(
            RecurringOperationRow(
                id = key,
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
                weekdays = input.rule.weekdays.toDbWeekdays(),
                month_day = input.rule.monthDay?.toLong(),
                occurrence_count = input.rule.count?.toLong(),
                track_from = input.trackFrom?.toDbDate(),
            ),
        )
        logChange(EntityType.RECURRING_OPERATION, key, ChangeType.CREATE)
    }

    override suspend fun plan(id: OperationId, input: OperationInput): RecurringOperationId {
        val key = id.value.toString()
        val rule = OneTimePlan.input(input)
        writer.write {
            val operation = database.operationQueries.selectById(key).executeAsOneOrNull() ?: throw DomainException.NotFound("Operation", key)
            if (operation.recurring_operation_id != null) throw DomainException.Conflict("Operation $key was posted from a rule")
            writeRule(key, rule)
            leaves(operation.outcome_account_id, operation.income_account_id)
            database.operationQueries.softDelete(now, now, key)
            logChange(EntityType.OPERATION, key, ChangeType.DELETE)
        }
        return RecurringOperationId(id.value)
    }

    /** A record with an id known beforehand: another device may have written it, or it was deleted here. */
    private fun WriteScope.writeRule(key: String, input: RecurringOperationInput) {
        val existing = queries.selectByIdIncludingDeleted(key).executeAsOneOrNull()
        if (existing == null) {
            insertRule(key, input, null)
        } else {
            if (existing.deleted_at != null) queries.restore(now, key)
            updateRule(key, input)
        }
    }

    override suspend fun update(
        id: RecurringOperationId,
        input: RecurringOperationInput,
        putBack: Boolean,
        keepWaiting: List<LocalDate>,
    ) {
        writer.write {
            keepWaiting.forEach { keepPayment(id, it) }
            updateRule(id.value.toString(), input, putBack)
        }
    }

    private fun WriteScope.keepPayment(id: RecurringOperationId, date: LocalDate) {
        val key = id.value.toString()
        val rule = queries.selectById(key).executeAsOneOrNull()?.toDomain() ?: throw DomainException.NotFound("RecurringOperation", key)
        if (isHandled(key, date)) return
        writeRule(ScheduleChange.keptId(id, date).value.toString(), RecurringOperationInput(rule.details, rule.comment, OneTimePlan.rule(date)))
    }

    private fun isHandled(ruleKey: String, date: LocalDate): Boolean = try {
        checkNotHandled(ruleKey, date, skipConflicts = true)
        false
    } catch (_: DomainException.Conflict) {
        true
    }

    private fun WriteScope.updateRule(key: String, input: RecurringOperationInput, putBack: Boolean = false) {
        val existing = queries.selectById(key).executeAsOneOrNull()
            ?: throw DomainException.NotFound("RecurringOperation", key)
        database.validateDetails(input.details, putBack = putBack)
        val columns = input.details.toColumns()
        val payeeId = (if (putBack) database.payeeInsteadOf(columns.payeeId) else null) ?: columns.payeeId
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
            payeeId = payeeId,
            comment = input.comment,
            startDate = input.rule.startDate.toDbDate(),
            endDate = input.rule.endDate?.toDbDate(),
            intervalUnit = input.rule.unit.name,
            intervalStep = input.rule.step.toLong(),
            weekdays = input.rule.weekdays.toDbWeekdays(),
            monthDay = input.rule.monthDay?.toLong(),
            occurrenceCount = input.rule.count?.toLong(),
            trackFrom = input.trackFrom?.toDbDate(),
            updatedAt = now,
            id = key,
        )
        leaves(existing.outcome_account_id, existing.income_account_id)
        if (putBack) {
            val before = setOf(existing.outcome_account_id, existing.income_account_id)
            returnsTo(*listOf(columns.outcomeAccountId, columns.incomeAccountId).filter { it !in before }.toTypedArray())
        }
        logChange(EntityType.RECURRING_OPERATION, key, ChangeType.UPDATE)
    }

    override suspend fun delete(id: RecurringOperationId) {
        writer.write { deleteRule(id.value.toString()) }
    }

    private fun WriteScope.deleteRule(key: String) {
        val row = queries.selectById(key).executeAsOneOrNull()
            ?: throw DomainException.NotFound("RecurringOperation", key)
        leaves(row.outcome_account_id, row.income_account_id)
        queries.softDelete(now, now, key)
        logChange(EntityType.RECURRING_OPERATION, key, ChangeType.DELETE)
    }

    override suspend fun restore(id: RecurringOperationId) {
        writer.write { restoreRule(id.value.toString()) }
    }

    private fun WriteScope.restoreRule(key: String) {
        val row = queries.selectByIdIncludingDeleted(key).executeAsOneOrNull()
            ?: throw DomainException.NotFound("RecurringOperation", key)
        if (row.deleted_at == null) return
        database.validateDetails(row.toDomain().details, putBack = true)
        database.payeeInsteadOf(row.payee_id)?.let { database.payeeQueries.reassignRecurring(it, now, key) }
        returnsTo(row.outcome_account_id, row.income_account_id)
        queries.restore(now, key)
        logChange(EntityType.RECURRING_OPERATION, key, ChangeType.UPDATE)
    }

    override suspend fun findByExternalRef(ref: ExternalRef): RecurringOperation? = withContext(dispatcher) {
        queries.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()?.toDomain()
    }

    override fun observeHandled(): Flow<Set<OccurrenceKey>> =
        occurrenceQueries.selectWithLiveOperation().asFlow().map { query ->
            withContext(dispatcher) {
                val rows = query.executeAsList()
                val posted = database.postedOperations(rows)
                rows.filter { it.isSkipped || it.id in posted }.mapTo(mutableSetOf()) { it.occurrenceKey() }
            }
        }

    private fun SelectWithLiveOperation.occurrenceKey() =
        OccurrenceKey(RecurringOperationId(recurring_operation_id.toUuid()), date.toLocalDate())

    override suspend fun settleKept(today: LocalDate) = writer.write {
        val rows = occurrenceQueries.selectWithLiveOperation().executeAsList()
        val live = database.postedOperations(rows)
        val posted = rows.filter { it.id in live }.mapTo(mutableSetOf()) { it.occurrenceKey() }
        val skipped = rows.filter { it.isSkipped }.map { it.occurrenceKey() }
        val reopened = rows.filter { it.deleted_at == null && !it.isSkipped && it.id !in live }.mapTo(mutableSetOf()) { it.occurrenceKey() }
        val rules = (queries.selectAll().executeAsList() + queries.selectOneTimeIncludingDeleted().executeAsList()).distinctBy { it.id }.map { it.toDomain() }
        val doubles = KeptPayments.doubles(rules, posted + skipped, posted, reopened, today)
        doubles.drop.forEach { deleteRule(it.value.toString()) }
        doubles.skip.forEach { writeOccurrence(it.recurringOperationId.value.toString(), it.date, OccurrenceState.SKIPPED, null) }
        doubles.restore.forEach {
            try {
                restoreRule(it.value.toString())
            } catch (_: DomainException) {
                // Its accounts have changed so that it can no longer be posted.
            }
        }
    }

    override suspend fun post(
        id: RecurringOperationId,
        occurrenceDate: LocalDate,
        operation: OperationInput,
        ruleUpdate: RecurringOperationInput?,
    ): OperationId {
        val key = id.value.toString()
        val operationId = idGenerator.newId()
        writer.write {
            queries.selectById(key).executeAsOneOrNull() ?: throw DomainException.NotFound("RecurringOperation", key)
            checkNotHandled(key, occurrenceDate, skipConflicts = true)
            insertOperationRow(operationId.toString(), NewOperation(operation, null, null, id))
            writeOccurrence(key, occurrenceDate, OccurrenceState.POSTED, operationId.toString())
            if (ruleUpdate != null) updateRule(key, ruleUpdate)
        }
        return OperationId(operationId)
    }

    override suspend fun skip(id: RecurringOperationId, date: LocalDate) {
        val key = id.value.toString()
        writer.write {
            queries.selectById(key).executeAsOneOrNull() ?: throw DomainException.NotFound("RecurringOperation", key)
            checkNotHandled(key, date, skipConflicts = false)
            writeOccurrence(key, date, OccurrenceState.SKIPPED, null)
        }
    }

    override suspend fun unskip(id: RecurringOperationId, date: LocalDate) {
        val key = id.value.toString()
        writer.write {
            val row = occurrenceQueries.selectByKey(key, date.toDbDate()).executeAsOneOrNull() ?: return@write
            if (row.deleted_at != null || row.state != OccurrenceState.SKIPPED.name) return@write
            occurrenceQueries.softDelete(now, now, row.id)
            logChange(EntityType.RECURRING_OCCURRENCE, row.id, ChangeType.DELETE)
        }
    }

    /**
     * An occurrence posted with a live operation cannot be posted or skipped again; a skipped one cannot be posted
     * ([skipConflicts] says that a skip counts as a conflict too). A taken-back skip or a posting whose operation was
     * deleted is awaited again.
     */
    private fun checkNotHandled(ruleKey: String, date: LocalDate, skipConflicts: Boolean) {
        val row = occurrenceQueries.selectByKey(ruleKey, date.toDbDate()).executeAsOneOrNull() ?: return
        if (row.id in database.postedOperations()) throw DomainException.Conflict("Occurrence is already posted: $ruleKey $date")
        if (skipConflicts && row.deleted_at == null && row.state == OccurrenceState.SKIPPED.name) {
            throw DomainException.Conflict("Occurrence is skipped: $ruleKey $date")
        }
    }

    /** One row per (rule, date): an existing one, even a taken-back skip, is reused instead of violating UNIQUE. */
    private fun WriteScope.writeOccurrence(ruleKey: String, date: LocalDate, state: OccurrenceState, operationKey: String?) {
        val existing = occurrenceQueries.selectByKey(ruleKey, date.toDbDate()).executeAsOneOrNull()
        if (existing == null) {
            val rowId = idGenerator.newId().toString()
            occurrenceQueries.insert(
                RecurringOccurrenceRow(
                    id = rowId,
                    recurring_operation_id = ruleKey,
                    date = date.toDbDate(),
                    state = state.name,
                    operation_id = operationKey,
                    created_at = now,
                    updated_at = now,
                    deleted_at = null,
                    author_id = authorId,
                ),
            )
            logChange(EntityType.RECURRING_OCCURRENCE, rowId, ChangeType.CREATE)
        } else {
            occurrenceQueries.updateState(state.name, operationKey, now, existing.id)
            logChange(EntityType.RECURRING_OCCURRENCE, existing.id, ChangeType.UPDATE)
        }
    }
}
