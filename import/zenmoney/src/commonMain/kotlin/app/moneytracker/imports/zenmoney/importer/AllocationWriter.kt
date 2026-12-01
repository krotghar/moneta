package app.moneytracker.imports.zenmoney.importer

import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.common.DomainException
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.ExternalSource
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.repository.BudgetRepository
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.MappedAllocation
import app.moneytracker.imports.zenmoney.model.SkipReason
import kotlinx.coroutines.flow.first
import kotlinx.datetime.YearMonth

internal class AllocationWriter(
    private val budget: BudgetRepository,
    private val resolver: ReferenceResolver,
    private val report: ReportBuilder,
) {
    /** Returns how many handled allocations lie before [startMonth] (they are reference-only). */
    suspend fun write(items: List<MappedAllocation>, startMonth: YearMonth, mainCurrency: CurrencyCode?): Int {
        if (items.isEmpty()) return 0
        val accepted = items.mapNotNull { item ->
            val category = resolver.categoryRef(item.categoryZenId)
            when {
                item.zeroSkipReason != null &&
                    (category == null || category.deletedLocally ||
                        (mainCurrency != null && item.amount.currency != mainCurrency)) ->
                    report.skipped(EntityKind.ALLOCATION, item.zeroSkipReason)
                mainCurrency != null && item.amount.currency != mainCurrency ->
                    report.skipped(EntityKind.ALLOCATION, SkipReason.BUDGET_CURRENCY_DIFFERS)
                category == null -> report.skipped(EntityKind.ALLOCATION, SkipReason.BUDGET_NO_CATEGORY)
                category.deletedLocally -> report.skipped(EntityKind.ALLOCATION, SkipReason.CATEGORY_DELETED_LOCALLY)
                else -> return@mapNotNull item to category.id
            }
            null
        }
        if (accepted.isEmpty()) return 0

        val liveByKey = budget.observeAllocations(accepted.minOf { it.first.month }, accepted.maxOf { it.first.month })
            .first()
            .associateBy { it.categoryId to it.month }

        class Pending(val change: AllocationChange, val created: Boolean, val reference: Boolean)

        val pending = mutableListOf<Pending>()
        var reference = 0
        for ((item, categoryId) in accepted) {
            val ref = ExternalRef(ExternalSource.ZENMONEY, item.externalId)
            val change = AllocationChange(categoryId, item.month, item.amount, ref)
            val isReference = item.month < startMonth && item.zeroSkipReason == null
            val existing = budget.findAllocationByExternalRef(ref)
            when {
                item.zeroSkipReason != null && (existing == null || existing.meta.deletedAt != null) ->
                    report.skipped(EntityKind.ALLOCATION, item.zeroSkipReason)
                existing != null && existing.meta.deletedAt != null -> report.deletedHere(EntityKind.ALLOCATION)
                existing != null -> when (
                    lwwDecision(existing.meta.updatedAt, item.zenChanged, existing.amount == item.amount)
                ) {
                    LwwDecision.UNCHANGED -> {
                        report.unchanged(EntityKind.ALLOCATION)
                        if (isReference) reference++
                    }
                    LwwDecision.LOCAL_EDIT_NEWER -> {
                        report.skipped(EntityKind.ALLOCATION, SkipReason.LOCAL_EDIT_NEWER)
                        if (isReference) reference++
                    }
                    LwwDecision.UPDATE -> pending += Pending(change, created = false, reference = isReference)
                }
                liveByKey.containsKey(categoryId to item.month) ->
                    report.skipped(EntityKind.ALLOCATION, SkipReason.BUDGET_USER_VALUE_KEPT)
                else -> pending += Pending(change, created = true, reference = isReference)
            }
        }
        val saved = saveChanges(pending.map { it.change }).toSet()
        for (item in pending) {
            if (item.change !in saved) continue
            if (item.created) report.created(EntityKind.ALLOCATION) else report.updated(EntityKind.ALLOCATION)
            if (item.reference) reference++
        }
        return reference
    }

    /**
     * One transaction; if the storage rejects it, changes go one by one so that only the bad one is lost.
     * Returns the changes that were written.
     */
    private suspend fun saveChanges(changes: List<AllocationChange>): List<AllocationChange> {
        if (changes.isEmpty()) return emptyList()
        try {
            budget.setAllocations(changes)
            return changes
        } catch (_: DomainException) {
            val saved = mutableListOf<AllocationChange>()
            for (change in changes) {
                try {
                    budget.setAllocations(listOf(change))
                    saved += change
                } catch (_: DomainException) {
                    report.skipped(EntityKind.ALLOCATION, SkipReason.RECORD_REJECTED)
                }
            }
            return saved
        }
    }
}
