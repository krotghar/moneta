package app.moneta.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneta.core.database.MonetaDatabase
import app.moneta.core.database.internal.ChangeType
import app.moneta.core.database.internal.EntityType
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.internal.toDbMonth
import app.moneta.core.model.budget.AllocationChange
import app.moneta.core.model.budget.BudgetAllocation
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.repository.BudgetRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.YearMonth
import app.moneta.core.database.Budget_allocation as BudgetAllocationRow

internal class SqlBudgetRepository(
    private val database: MonetaDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : BudgetRepository {
    private val allocations get() = database.budgetAllocationQueries

    override fun observeAllocations(from: YearMonth, to: YearMonth): Flow<List<BudgetAllocation>> =
        allocations.selectRange(from.toDbMonth(), to.toDbMonth()).asFlow().mapToList(dispatcher)
            .map { rows -> rows.map { it.toDomain() } }

    override suspend fun setAllocations(changes: List<AllocationChange>) {
        writer.write {
            // Before the first write: money moved off a deleted category may be all that keeps it.
            changes.map { it.categoryId.value.toString() to it.month.toDbMonth() }
                .filter { (category, month) -> allocations.selectByCategoryAndMonth(category, month).executeAsOneOrNull() == null }
                .forEach { (category, _) -> database.requireCategory(category) }
            for (change in changes) {
                val categoryKey = change.categoryId.value.toString()
                val monthKey = change.month.toDbMonth()
                val existing = allocations.selectByCategoryAndMonth(categoryKey, monthKey).executeAsOneOrNull()
                if (existing != null) {
                    allocations.updateAmount(
                        amount = change.amount.amountMinor,
                        currency = change.amount.currency.value,
                        updatedAt = now,
                        externalSource = change.externalRef?.source?.name,
                        externalId = change.externalRef?.id,
                        id = existing.id,
                    )
                    logChange(EntityType.BUDGET_ALLOCATION, existing.id, ChangeType.UPDATE)
                } else {
                    val id = idGenerator.newId().toString()
                    allocations.insert(
                        BudgetAllocationRow(
                            id = id,
                            category_id = categoryKey,
                            month = monthKey,
                            amount = change.amount.amountMinor,
                            currency = change.amount.currency.value,
                            external_source = change.externalRef?.source?.name,
                            external_id = change.externalRef?.id,
                            created_at = now,
                            updated_at = now,
                            deleted_at = null,
                            author_id = authorId,
                        ),
                    )
                    logChange(EntityType.BUDGET_ALLOCATION, id, ChangeType.CREATE)
                }
            }
        }
    }

    override suspend fun findAllocationByExternalRef(ref: ExternalRef): BudgetAllocation? = withContext(dispatcher) {
        allocations.selectByExternal(ref.source.name, ref.id).executeAsOneOrNull()?.toDomain()
    }
}
