package app.moneytracker.core.model.repository

import app.moneytracker.core.model.budget.AllocationChange
import app.moneytracker.core.model.budget.BudgetAllocation
import app.moneytracker.core.model.budget.BudgetFlow
import app.moneytracker.core.model.common.ExternalRef
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.YearMonth

interface BudgetRepository {
    /** Inclusive range, ordered by month, category. */
    fun observeAllocations(from: YearMonth, to: YearMonth): Flow<List<BudgetAllocation>>

    /** Raw money movements on budget accounts, see the budget data contract. */
    fun observeBudgetFlows(): Flow<List<BudgetFlow>>

    /** Single transaction; (category, month) is created or updated. */
    suspend fun setAllocations(changes: List<AllocationChange>)
    /**
     * Finds the record by its import key, including soft-deleted ones (check `meta.deletedAt`),
     * so that a repeated import does not recreate what the user deleted.
     */
    suspend fun findAllocationByExternalRef(ref: ExternalRef): BudgetAllocation?
}
