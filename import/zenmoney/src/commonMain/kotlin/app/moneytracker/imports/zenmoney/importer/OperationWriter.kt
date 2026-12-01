package app.moneytracker.imports.zenmoney.importer

import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.operation.NewOperation
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationInput
import app.moneytracker.core.model.repository.OperationRepository
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedDeletedOperation
import app.moneytracker.imports.zenmoney.model.MappedOperation
import app.moneytracker.imports.zenmoney.model.SkipReason

internal class OperationWriter(
    private val operations: OperationRepository,
    private val resolver: ReferenceResolver,
    private val report: ReportBuilder,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
) {
    /** How many existing operations would need a recurring link we cannot set after creation. */
    var recurringLinkNotUpdated: Int = 0
        private set

    suspend fun write(
        items: List<MappedOperation>,
        deleted: List<MappedDeletedOperation>,
        onProgress: (done: Int, total: Int) -> Unit,
    ) {
        val total = items.size
        val batch = mutableListOf<NewOperation>()
        val seen = mutableSetOf<String>()
        var processed = 0
        var lastReported = -1

        suspend fun flush() {
            if (batch.isEmpty()) return
            createBatch(batch.toList())
            batch.clear()
            lastReported = processed
            onProgress(processed, total)
        }

        for (item in items) {
            processed++
            if (!seen.add(item.zenId)) continue
            val ref = ExternalRef(ExternalSource.ZENMONEY, item.zenId)
            val existing = operations.findByExternalRef(ref)
            when {
                existing == null -> {
                    val prepared = prepareNew(item, ref)
                    if (prepared != null) batch += prepared
                    if (batch.size >= batchSize) flush()
                }
                existing.meta.deletedAt != null -> report.deletedHere(EntityKind.OPERATION)
                else -> syncExisting(existing, item)
            }
        }
        flush()
        if (lastReported != total) onProgress(total, total)
        deleted.forEach { deleteIfNeeded(it) }
    }

    /** The batch is one transaction; if the storage rejects it, the items go one by one so that only the bad one is lost. */
    private suspend fun createBatch(items: List<NewOperation>) {
        try {
            operations.createAll(items)
            report.created(EntityKind.OPERATION, items.size)
        } catch (_: DomainException) {
            for (item in items) {
                try {
                    operations.createAll(listOf(item))
                    report.created(EntityKind.OPERATION)
                } catch (_: DomainException) {
                    report.skipped(EntityKind.OPERATION, SkipReason.RECORD_REJECTED)
                }
            }
        }
    }

    private suspend fun prepareNew(item: MappedOperation, ref: ExternalRef): NewOperation? {
        val resolved = when (val resolution = resolver.resolveDetails(item.details)) {
            is DetailsResolution.Skipped -> {
                report.skipped(EntityKind.OPERATION, resolution.reason)
                return null
            }
            is DetailsResolution.Resolved -> resolution
        }
        if (resolved.categoryDeletedLocally) {
            report.skipped(EntityKind.OPERATION, SkipReason.CATEGORY_DELETED_LOCALLY)
        }
        return NewOperation(
            input = item.toInput(resolved),
            externalRef = ref,
            originalPayee = item.originalPayee,
            recurringOperationId = resolver.recurringId(item.recurringZenId),
            createdAt = item.zenCreated,
        )
    }

    private suspend fun syncExisting(existing: Operation, item: MappedOperation) {
        val resolved = when (val resolution = resolver.resolveDetails(item.details, existing.details)) {
            is DetailsResolution.Skipped -> {
                report.skipped(EntityKind.OPERATION, resolution.reason)
                return
            }
            is DetailsResolution.Resolved -> resolution
        }
        if (resolved.categoryDeletedLocally) {
            report.skipped(EntityKind.OPERATION, SkipReason.CATEGORY_DELETED_LOCALLY)
        }
        if (resolver.recurringId(item.recurringZenId) != existing.recurringOperationId) recurringLinkNotUpdated++
        val input = item.toInput(resolved)
        val same = existing.date == input.date && existing.details == input.details &&
            existing.comment == input.comment && existing.tagIds == input.tagIds
        val decision = if (!same && isOriginalBackfill(existing, input)) {
            LwwDecision.UPDATE
        } else {
            lwwDecision(existing.meta.updatedAt, item.zenChanged, same)
        }
        when (decision) {
            LwwDecision.UNCHANGED -> report.unchanged(EntityKind.OPERATION)
            LwwDecision.LOCAL_EDIT_NEWER -> report.skipped(EntityKind.OPERATION, SkipReason.LOCAL_EDIT_NEWER)
            LwwDecision.UPDATE -> try {
                operations.update(existing.id, input)
                report.updated(EntityKind.OPERATION)
            } catch (_: DomainException) {
                report.skipped(EntityKind.OPERATION, SkipReason.RECORD_REJECTED)
            }
        }
    }

    private suspend fun deleteIfNeeded(item: MappedDeletedOperation) {
        val existing = operations.findByExternalRef(ExternalRef(ExternalSource.ZENMONEY, item.zenId))
        when {
            existing == null -> report.skipped(EntityKind.OPERATION, SkipReason.ZEN_DELETED)
            existing.meta.deletedAt != null -> report.unchanged(EntityKind.OPERATION)
            item.zenChanged > existing.meta.updatedAt -> {
                operations.delete(existing.id)
                report.updated(EntityKind.OPERATION)
            }
            else -> report.skipped(EntityKind.OPERATION, SkipReason.LOCAL_EDIT_NEWER)
        }
    }

    /**
     * Operations imported before 2.19 have no original amount. Adding it is not a local edit to protect by LWW: the
     * rest of the operation must be the same, and the original amount must be absent here.
     */
    private fun isOriginalBackfill(existing: Operation, input: OperationInput): Boolean {
        val existingDetails = existing.details
        val incoming = input.details
        val stripped = when {
            existingDetails is OperationDetails.Expense && existingDetails.original == null &&
                incoming is OperationDetails.Expense && incoming.original != null ->
                incoming.copy(original = null, conversionSource = null)
            existingDetails is OperationDetails.Income && existingDetails.original == null &&
                incoming is OperationDetails.Income && incoming.original != null ->
                incoming.copy(original = null, conversionSource = null)
            else -> return false
        }
        return existing.date == input.date && existingDetails == stripped && existing.comment == input.comment &&
            existing.tagIds == input.tagIds
    }

    private fun MappedOperation.toInput(resolved: DetailsResolution.Resolved) = OperationInput(
        date = date,
        details = resolved.details,
        comment = comment,
        tagIds = resolver.labelIds(labelZenIds),
    )

    private companion object {
        const val DEFAULT_BATCH_SIZE = 500
    }
}
