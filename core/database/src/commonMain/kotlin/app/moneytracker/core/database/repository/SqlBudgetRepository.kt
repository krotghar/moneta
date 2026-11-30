package app.moneytracker.core.database.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.moneytracker.core.database.MoneyTrackerDatabase
import app.moneytracker.core.database.internal.ChangeType
import app.moneytracker.core.database.internal.EntityType
import app.moneytracker.core.database.internal.RecordWriter
import app.moneytracker.core.database.internal.toDbMonth
import app.moneytracker.core.database.internal.toUuid
import app.moneytracker.core.database.internal.toYearMonth
import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.budget.BudgetAllocation
import app.moneytracker.core.model.budget.BudgetFlow
import app.moneytracker.core.model.budget.FlowDirection
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.IdGenerator
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.OperationKind
import app.moneytracker.core.model.repository.BudgetRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.YearMonth
import app.moneytracker.core.database.Budget_allocation as BudgetAllocationRow

internal class SqlBudgetRepository(
    private val database: MoneyTrackerDatabase,
    private val writer: RecordWriter,
    private val idGenerator: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
) : BudgetRepository {
    private val allocations get() = database.budgetAllocationQueries

    override fun observeAllocations(from: YearMonth, to: YearMonth): Flow<List<BudgetAllocation>> =
        allocations.selectRange(from.toDbMonth(), to.toDbMonth()).asFlow().mapToList(dispatcher)
            .map { rows -> rows.map { it.toDomain() } }

    override fun observeBudgetFlows(): Flow<List<BudgetFlow>> =
        database.operationQueries.budgetFlows { month, kind, direction, categoryId, currency, amount ->
            BudgetFlow(
                month = month.toYearMonth(),
                kind = OperationKind.valueOf(kind),
                direction = FlowDirection.valueOf(direction),
                categoryId = categoryId?.let { CategoryId(it.toUuid()) },
                amount = Money(amount ?: 0L, CurrencyCode(currency)),
            )
        }.asFlow().mapToList(dispatcher).map { flows ->
            flows.sortedWith(
                compareBy<BudgetFlow>({ it.month }, { it.kind.ordinal }, { it.direction.ordinal })
                    .thenBy { it.categoryId?.value?.toString().orEmpty() }
                    .thenBy { it.amount.currency.value },
            )
        }

    override suspend fun setAllocations(changes: List<AllocationChange>) {
        writer.write {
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
                    database.requireCategory(categoryKey)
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
