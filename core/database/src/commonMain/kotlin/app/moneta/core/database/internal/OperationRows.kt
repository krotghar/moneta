package app.moneta.core.database.internal

import app.moneta.core.database.repository.toColumns
import app.moneta.core.database.repository.validateDetails
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.database.Operation as OperationRow

/** Inserts an operation with its tags and the change log entry; shared by operation and recurring repositories. */
internal fun WriteScope.insertOperationRow(key: String, item: NewOperation) {
    val input = item.input
    database.validateDetails(input.details, input.tagIds)
    val columns = input.details.toColumns()
    database.operationQueries.insert(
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
            reconciled = 0,
        ),
    )
    input.tagIds.forEach { database.operationQueries.insertTag(key, it.value.toString()) }
    logChange(EntityType.OPERATION, key, ChangeType.CREATE)
}
